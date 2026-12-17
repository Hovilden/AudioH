//! Session security for AudioH.
//!
//! The handshake uses ephemeral ECDH over NIST P-256. The server also signs its
//! offer with a persistent identity key, so the Android client can pin the PC on
//! first use and detect a later impersonation. Audio and control packets are
//! protected with AES-256-GCM keys derived with HKDF-SHA256.
//!
//! The media header stays on AS2P v9. Only the Opus payload is encrypted, which
//! keeps tick/sequence handling, resend requests and jitter accounting untouched.

use aes_gcm::aead::{Aead, KeyInit, Payload};
use aes_gcm::{Aes256Gcm, Nonce};
use hkdf::Hkdf;
use p256::ecdsa::signature::Signer;
use p256::ecdsa::{Signature, SigningKey};
use p256::elliptic_curve::sec1::ToEncodedPoint;
use p256::{ecdh::diffie_hellman, PublicKey, SecretKey};
use rand::{rngs::OsRng, RngCore};
use sha2::Sha256;
use std::path::PathBuf;

pub const PROTOCOL_VERSION: u8 = 10;
pub const OFFER_PREFIX: &[u8] = b"AS2P_OFFER";
pub const CONNECT_PREFIX: &[u8] = b"AS2P_CONNECT";
pub const CONTROL_PREFIX: &[u8] = b"AS2P_CTL2";
pub const READY_COMMAND: &[u8] = b"AS2P_READY";
pub const GOODBYE_COMMAND: &[u8] = b"AS2P_GOODBYE";

const OFFER_CONTEXT: &[u8] = b"AS2P-OFFER-V10";
const KEY_INFO_SERVER_TO_CLIENT: &[u8] = b"AudioH/v10/server-to-client";
const KEY_INFO_CLIENT_TO_SERVER: &[u8] = b"AudioH/v10/client-to-server";
const PUBLIC_KEY_LEN: usize = 65;
const NONCE_LEN: usize = 16;
const TAG_LEN: usize = 16;
const CONTROL_NONCE_LEN: usize = 12;

/// Long-lived P-256 identity of this PC. It is only used to sign offers; it
/// never touches the audio keys.
pub struct Identity {
    secret: SecretKey,
    public: [u8; PUBLIC_KEY_LEN],
}

impl Identity {
    pub fn load_or_create() -> Result<Self, String> {
        if let Some(path) = identity_path() {
            match std::fs::read(&path) {
                Ok(raw) => {
                    // Never silently rotate an existing identity: doing so would
                    // break the TOFU pin stored on the phone with no explanation.
                    if raw.len() != 32 {
                        return Err(format!(
                            "La identidad segura de AudioH está dañada ({}). Restaura el archivo o elimínalo para emparejar de nuevo.",
                            path.display()
                        ));
                    }
                    let secret = SecretKey::from_slice(&raw).map_err(|_| {
                        format!(
                            "La identidad segura de AudioH no es válida ({}). Restaura el archivo o elimínalo para emparejar de nuevo.",
                            path.display()
                        )
                    })?;
                    return Ok(Self::from_secret(secret));
                }
                Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
                Err(error) => {
                    return Err(format!("No se pudo leer la identidad segura: {error}"));
                }
            }
            let secret = SecretKey::random(&mut OsRng);
            if let Some(parent) = path.parent() {
                std::fs::create_dir_all(parent).map_err(|error| error.to_string())?;
            }
            write_private(&path, &secret.to_bytes())?;
            return Ok(Self::from_secret(secret));
        }
        Ok(Self::ephemeral())
    }

    pub fn ephemeral() -> Self {
        Self::from_secret(SecretKey::random(&mut OsRng))
    }

    fn from_secret(secret: SecretKey) -> Self {
        let point = secret.public_key().to_encoded_point(false);
        let mut public = [0u8; PUBLIC_KEY_LEN];
        public.copy_from_slice(point.as_bytes());
        Self { secret, public }
    }

    pub fn public_key(&self) -> &[u8; PUBLIC_KEY_LEN] {
        &self.public
    }

    pub fn sign_offer(&self, server_public: &[u8], server_nonce: &[u8]) -> Result<Vec<u8>, String> {
        let mut message = Vec::with_capacity(OFFER_CONTEXT.len() + server_public.len() + 16 + 65);
        message.extend_from_slice(OFFER_CONTEXT);
        message.extend_from_slice(server_public);
        message.extend_from_slice(server_nonce);
        message.extend_from_slice(&self.public);
        let signing = SigningKey::from_bytes(&self.secret.to_bytes())
            .map_err(|error| format!("identity key: {error}"))?;
        let signature: Signature = signing.sign(&message);
        Ok(der_encode(&signature.to_bytes()[..]))
    }
}

fn identity_path() -> Option<PathBuf> {
    Some(dirs::config_dir()?.join("AudioH").join("identity.key"))
}

fn write_private(path: &PathBuf, bytes: &[u8]) -> Result<(), String> {
    #[cfg(unix)]
    {
        use std::io::Write;
        use std::os::unix::fs::OpenOptionsExt;
        let mut file = std::fs::OpenOptions::new()
            .create(true)
            .truncate(true)
            .write(true)
            .mode(0o600)
            .open(path)
            .map_err(|error| error.to_string())?;
        file.write_all(bytes).map_err(|error| error.to_string())?;
        return Ok(());
    }
    #[cfg(not(unix))]
    {
        std::fs::write(path, bytes).map_err(|error| error.to_string())
    }
}

/// Ephemeral P-256 key and random challenge for one listening session.
pub struct ServerEphemeral {
    secret: SecretKey,
    pub public: [u8; PUBLIC_KEY_LEN],
    pub nonce: [u8; NONCE_LEN],
}

impl ServerEphemeral {
    pub fn new() -> Result<Self, String> {
        let secret = SecretKey::random(&mut OsRng);
        let point = secret.public_key().to_encoded_point(false);
        let mut public = [0u8; PUBLIC_KEY_LEN];
        public.copy_from_slice(point.as_bytes());
        let mut nonce = [0u8; NONCE_LEN];
        OsRng.fill_bytes(&mut nonce);
        Ok(Self {
            secret,
            public,
            nonce,
        })
    }
}

/// Full offer sent in reply to `AS2P_DISCOVER`.
///
/// Layout:
/// ```text
///   0..10    "AS2P_OFFER"
///  10        protocol version (10)
///  11..76    server ephemeral public key (uncompressed P-256)
///  76..92    server nonce
///  92..157   server identity public key
/// 157..159   signature length (u16, little-endian)
/// 159..      DER ECDSA signature (SHA-256)
/// ```
pub fn build_offer(identity: &Identity, ephemeral: &ServerEphemeral) -> Result<Vec<u8>, String> {
    let signature = identity.sign_offer(&ephemeral.public, &ephemeral.nonce)?;
    let mut offer = Vec::with_capacity(159 + signature.len());
    offer.extend_from_slice(OFFER_PREFIX);
    offer.push(PROTOCOL_VERSION);
    offer.extend_from_slice(&ephemeral.public);
    offer.extend_from_slice(&ephemeral.nonce);
    offer.extend_from_slice(identity.public_key());
    offer.extend_from_slice(&(signature.len() as u16).to_le_bytes());
    offer.extend_from_slice(&signature);
    Ok(offer)
}

pub const CONNECT_LEN: usize = 12 + PUBLIC_KEY_LEN + NONCE_LEN + NONCE_LEN + 4 + 1;

#[derive(Debug)]
pub struct ConnectInfo {
    pub client_public: [u8; PUBLIC_KEY_LEN],
    pub server_nonce: [u8; NONCE_LEN],
    pub client_nonce: [u8; NONCE_LEN],
    pub bitrate: i32,
    pub complexity: u8,
}

pub fn parse_connect(packet: &[u8]) -> Option<ConnectInfo> {
    if packet.len() < CONNECT_LEN || &packet[0..12] != CONNECT_PREFIX {
        return None;
    }
    let mut client_public = [0u8; PUBLIC_KEY_LEN];
    client_public.copy_from_slice(&packet[12..77]);
    let mut server_nonce = [0u8; NONCE_LEN];
    server_nonce.copy_from_slice(&packet[77..93]);
    let mut client_nonce = [0u8; NONCE_LEN];
    client_nonce.copy_from_slice(&packet[93..109]);
    let bitrate = i32::from_le_bytes(packet[109..113].try_into().ok()?);
    let complexity = packet[113];
    Some(ConnectInfo {
        client_public,
        server_nonce,
        client_nonce,
        bitrate,
        complexity,
    })
}

#[derive(Clone)]
pub struct SessionKeys {
    pub server_to_client: [u8; 32],
    pub client_to_server: [u8; 32],
}

pub fn derive_session_keys(
    ephemeral: &ServerEphemeral,
    client_public: &[u8; PUBLIC_KEY_LEN],
    server_nonce: &[u8; NONCE_LEN],
    client_nonce: &[u8; NONCE_LEN],
) -> Result<SessionKeys, String> {
    let peer = PublicKey::from_sec1_bytes(client_public)
        .map_err(|error| format!("invalid client key: {error}"))?;
    if peer == ephemeral.secret.public_key() {
        return Err("client key repeats the server key".into());
    }
    let shared = diffie_hellman(ephemeral.secret.to_nonzero_scalar(), peer.as_affine());
    let mut salt = [0u8; NONCE_LEN * 2];
    salt[..NONCE_LEN].copy_from_slice(server_nonce);
    salt[NONCE_LEN..].copy_from_slice(client_nonce);
    let hkdf = Hkdf::<Sha256>::new(Some(&salt), &shared.raw_secret_bytes()[..]);
    let mut server_to_client = [0u8; 32];
    let mut client_to_server = [0u8; 32];
    hkdf.expand(KEY_INFO_SERVER_TO_CLIENT, &mut server_to_client)
        .map_err(|error| format!("hkdf: {error}"))?;
    hkdf.expand(KEY_INFO_CLIENT_TO_SERVER, &mut client_to_server)
        .map_err(|error| format!("hkdf: {error}"))?;
    Ok(SessionKeys {
        server_to_client,
        client_to_server,
    })
}

/// One direction of an established session.
pub struct SessionCipher {
    key: [u8; 32],
}

impl SessionCipher {
    pub fn new(key: &[u8; 32]) -> Self {
        Self { key: *key }
    }

    fn cipher(&self) -> Result<Aes256Gcm, String> {
        Aes256Gcm::new_from_slice(&self.key).map_err(|_| "invalid AES key".to_string())
    }

    /// Encrypts an Opus frame. The nonce is derived from the media tick, so a
    /// retransmission reuses the exact same ciphertext (same tick, same
    /// plaintext). The mutable flags/sequence stay outside the AEAD associated
    /// data so the cache can be resent without re-encrypting.
    pub fn encrypt_audio(
        &self,
        tick: u64,
        send_ts_ms: u64,
        plaintext: &[u8],
    ) -> Result<Vec<u8>, String> {
        let aad = audio_aad(tick, send_ts_ms);
        let nonce = audio_nonce(tick);
        let cipher = self.cipher()?;
        cipher
            .encrypt(
                &Nonce::from(nonce),
                Payload {
                    msg: plaintext,
                    aad: &aad,
                },
            )
            .map_err(|_| "audio encryption failed".to_string())
    }

    #[allow(dead_code)]
    pub fn decrypt_audio(
        &self,
        tick: u64,
        send_ts_ms: u64,
        ciphertext: &[u8],
    ) -> Result<Vec<u8>, String> {
        let aad = audio_aad(tick, send_ts_ms);
        let nonce = audio_nonce(tick);
        let cipher = self.cipher()?;
        cipher
            .decrypt(
                &Nonce::from(nonce),
                Payload {
                    msg: ciphertext,
                    aad: &aad,
                },
            )
            .map_err(|_| "audio authentication failed".to_string())
    }

    /// Authenticated control message: prefix + random nonce + ciphertext+tag.
    pub fn encrypt_control(&self, plaintext: &[u8]) -> Result<Vec<u8>, String> {
        let mut nonce = [0u8; CONTROL_NONCE_LEN];
        OsRng.fill_bytes(&mut nonce);
        let cipher = self.cipher()?;
        let ciphertext = cipher
            .encrypt(
                &Nonce::from(nonce),
                Payload {
                    msg: plaintext,
                    aad: CONTROL_PREFIX,
                },
            )
            .map_err(|_| "control encryption failed".to_string())?;
        let mut packet =
            Vec::with_capacity(CONTROL_PREFIX.len() + CONTROL_NONCE_LEN + ciphertext.len());
        packet.extend_from_slice(CONTROL_PREFIX);
        packet.extend_from_slice(&nonce);
        packet.extend_from_slice(&ciphertext);
        Ok(packet)
    }

    pub fn decrypt_control(&self, packet: &[u8]) -> Result<Vec<u8>, String> {
        if packet.len() < CONTROL_PREFIX.len() + CONTROL_NONCE_LEN + TAG_LEN
            || &packet[..CONTROL_PREFIX.len()] != CONTROL_PREFIX
        {
            return Err("invalid control packet".into());
        }
        let nonce_start = CONTROL_PREFIX.len();
        let nonce: [u8; CONTROL_NONCE_LEN] = packet[nonce_start..nonce_start + CONTROL_NONCE_LEN]
            .try_into()
            .map_err(|_| "invalid control nonce".to_string())?;
        let ciphertext = &packet[nonce_start + CONTROL_NONCE_LEN..];
        let cipher = self.cipher()?;
        cipher
            .decrypt(
                &Nonce::from(nonce),
                Payload {
                    msg: ciphertext,
                    aad: CONTROL_PREFIX,
                },
            )
            .map_err(|_| "control authentication failed".to_string())
    }
}

fn audio_aad(tick: u64, send_ts_ms: u64) -> Vec<u8> {
    let mut aad = Vec::with_capacity(26);
    aad.extend_from_slice(b"AS2P_AUDIO");
    aad.extend_from_slice(&tick.to_le_bytes());
    aad.extend_from_slice(&send_ts_ms.to_le_bytes());
    aad
}

fn audio_nonce(tick: u64) -> [u8; CONTROL_NONCE_LEN] {
    let mut nonce = [0u8; CONTROL_NONCE_LEN];
    nonce[4..].copy_from_slice(&tick.to_le_bytes());
    nonce
}

/// Minimal DER encoder for a fixed-size ECDSA r||s signature. The Android
/// client verifies with `SHA256withECDSA`, which expects DER.
fn der_encode(raw: &[u8]) -> Vec<u8> {
    fn integer(bytes: &[u8]) -> Vec<u8> {
        let mut start = 0;
        while start + 1 < bytes.len() && bytes[start] == 0 {
            start += 1;
        }
        let value = &bytes[start..];
        let mut out = Vec::with_capacity(value.len() + 3);
        out.push(0x02);
        let needs_pad = value.first().is_some_and(|byte| byte & 0x80 != 0);
        out.push((value.len() + usize::from(needs_pad)) as u8);
        if needs_pad {
            out.push(0);
        }
        out.extend_from_slice(value);
        out
    }

    let half = raw.len() / 2;
    let r = integer(&raw[..half]);
    let s = integer(&raw[half..]);
    let mut body = Vec::with_capacity(r.len() + s.len());
    body.extend_from_slice(&r);
    body.extend_from_slice(&s);
    let mut der = Vec::with_capacity(body.len() + 2);
    der.push(0x30);
    der.push(body.len() as u8);
    der.extend_from_slice(&body);
    der
}

#[cfg(test)]
mod tests {
    use super::*;
    use p256::ecdsa::signature::Verifier;
    use p256::ecdsa::VerifyingKey;

    fn keypair() -> (SecretKey, [u8; PUBLIC_KEY_LEN]) {
        let secret = SecretKey::random(&mut OsRng);
        let mut public = [0u8; PUBLIC_KEY_LEN];
        public.copy_from_slice(secret.public_key().to_encoded_point(false).as_bytes());
        (secret, public)
    }

    #[test]
    fn offer_is_signed_and_verifiable() {
        let identity = Identity::ephemeral();
        let ephemeral = ServerEphemeral::new().unwrap();
        let offer = build_offer(&identity, &ephemeral).unwrap();
        assert_eq!(&offer[..10], OFFER_PREFIX);
        assert_eq!(offer[10], PROTOCOL_VERSION);

        let sig_len = u16::from_le_bytes(offer[157..159].try_into().unwrap()) as usize;
        let mut context = Vec::new();
        context.extend_from_slice(OFFER_CONTEXT);
        context.extend_from_slice(&offer[11..76]);
        context.extend_from_slice(&offer[76..92]);
        context.extend_from_slice(&offer[92..157]);
        let verifying = VerifyingKey::from_sec1_bytes(&offer[92..157]).unwrap();
        let signature = Signature::from_der(&offer[159..159 + sig_len]).unwrap();
        assert!(verifying.verify(&context, &signature).is_ok());
    }

    #[test]
    fn handshake_derives_matching_keys_and_round_trips_audio() {
        let ephemeral = ServerEphemeral::new().unwrap();
        let (client_secret, client_public) = keypair();
        let client_nonce = [7u8; NONCE_LEN];
        let server_keys =
            derive_session_keys(&ephemeral, &client_public, &ephemeral.nonce, &client_nonce)
                .unwrap();

        // Derive the same secret from the client side to prove both ends agree.
        let peer = PublicKey::from_sec1_bytes(&ephemeral.public).unwrap();
        let shared = diffie_hellman(client_secret.to_nonzero_scalar(), peer.as_affine());
        let mut salt = [0u8; NONCE_LEN * 2];
        salt[..NONCE_LEN].copy_from_slice(&ephemeral.nonce);
        salt[NONCE_LEN..].copy_from_slice(&client_nonce);
        let hkdf = Hkdf::<Sha256>::new(Some(&salt), &shared.raw_secret_bytes()[..]);
        let mut client_s2c = [0u8; 32];
        let mut client_c2s = [0u8; 32];
        hkdf.expand(KEY_INFO_SERVER_TO_CLIENT, &mut client_s2c)
            .unwrap();
        hkdf.expand(KEY_INFO_CLIENT_TO_SERVER, &mut client_c2s)
            .unwrap();
        assert_eq!(server_keys.server_to_client, client_s2c);
        assert_eq!(server_keys.client_to_server, client_c2s);

        let s2c = SessionCipher::new(&server_keys.server_to_client);
        let c2s = SessionCipher::new(&server_keys.client_to_server);
        let encrypted = s2c.encrypt_audio(42, 900, b"opus-frame").unwrap();
        assert_eq!(
            s2c.decrypt_audio(42, 900, &encrypted).unwrap(),
            b"opus-frame"
        );
        assert_ne!(encrypted, b"opus-frame");

        let control = c2s.encrypt_control(b"AS2P_ALIVE").unwrap();
        assert_eq!(c2s.decrypt_control(&control).unwrap(), b"AS2P_ALIVE");
    }

    #[test]
    fn tampering_is_rejected() {
        let keys = SessionKeys {
            server_to_client: [1u8; 32],
            client_to_server: [2u8; 32],
        };
        let s2c = SessionCipher::new(&keys.server_to_client);
        let mut encrypted = s2c.encrypt_audio(10, 200, b"payload").unwrap();
        encrypted[0] ^= 0x40;
        assert!(s2c.decrypt_audio(10, 200, &encrypted).is_err());

        let mut control = s2c.encrypt_control(b"AS2P_STATS").unwrap();
        let last = control.len() - 1;
        control[last] ^= 1;
        assert!(s2c.decrypt_control(&control).is_err());
    }

    #[test]
    fn connect_round_trips() {
        let (_, public) = keypair();
        let mut packet = Vec::new();
        packet.extend_from_slice(CONNECT_PREFIX);
        packet.extend_from_slice(&public);
        packet.extend_from_slice(&[3u8; NONCE_LEN]);
        packet.extend_from_slice(&[4u8; NONCE_LEN]);
        packet.extend_from_slice(&160_000i32.to_le_bytes());
        packet.push(8);
        let parsed = parse_connect(&packet).unwrap();
        assert_eq!(parsed.client_public, public);
        assert_eq!(parsed.server_nonce, [3u8; NONCE_LEN]);
        assert_eq!(parsed.client_nonce, [4u8; NONCE_LEN]);
        assert_eq!(parsed.bitrate, 160_000);
        assert_eq!(parsed.complexity, 8);
    }

    #[test]
    fn der_encoding_has_expected_shape() {
        let raw = [0x80u8; 64];
        let der = der_encode(&raw);
        assert_eq!(der[0], 0x30);
        assert_eq!(der[2], 0x02);
        // High bit forces a leading zero in both integers.
        assert_eq!(der[4], 0);
        assert_eq!(der[4 + 33 + 2], 0);
    }
}
