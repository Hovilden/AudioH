// Generates deterministic cross-language test vectors for SecureSession.kt.
// Run once, copy the JSON into android/app/src/test/java/.../SecureSessionTest.kt.
import crypto from "node:crypto";

const CURVE = "prime256v1";

function scalar() {
  while (true) {
    const value = crypto.randomBytes(32);
    try {
      const ecdh = crypto.createECDH(CURVE);
      ecdh.setPrivateKey(value);
      return { scalar: value, publicKey: ecdh.getPublicKey() };
    } catch {
      // Invalid scalar, try again.
    }
  }
}

function hkdf(ikm, salt, info) {
  return Buffer.from(crypto.hkdfSync("sha256", ikm, salt, Buffer.from(info), 32));
}

function gcm(key, nonce, aad, plaintext) {
  const cipher = crypto.createCipheriv("aes-256-gcm", key, nonce);
  cipher.setAAD(aad);
  const body = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  return Buffer.concat([body, cipher.getAuthTag()]);
}

const IDENTITY_CONTEXT = Buffer.from("AS2P-OFFER-V10");
const P256_SPKI = Buffer.from(
  "3059301306072a8648ce3d020106082a8648ce3d030107034200",
  "hex"
);

const server = scalar();
const client = scalar();
const identity = crypto.generateKeyPairSync("ec", { namedCurve: CURVE });
const identityJwk = identity.publicKey.export({ format: "jwk" });
const identityPoint = Buffer.concat([
  Buffer.from([4]),
  Buffer.from(identityJwk.x, "base64url"),
  Buffer.from(identityJwk.y, "base64url"),
]);

const serverNonce = Buffer.from("000102030405060708090a0b0c0d0e0f", "hex");
const clientNonce = Buffer.from("101112131415161718191a1b1c1d1e1f", "hex");
const offerSigned = Buffer.concat([
  IDENTITY_CONTEXT,
  server.publicKey,
  serverNonce,
  identityPoint,
]);
const signature = crypto.sign("sha256", offerSigned, {
  key: identity.privateKey,
  dsaEncoding: "der",
});
const offer = Buffer.concat([
  Buffer.from("AS2P_OFFER"),
  Buffer.from([10]),
  server.publicKey,
  serverNonce,
  identityPoint,
  Buffer.from([signature.length & 0xff, signature.length >> 8]),
  signature,
]);

const ecdh = crypto.createECDH(CURVE);
ecdh.setPrivateKey(client.scalar);
const shared = ecdh.computeSecret(server.publicKey);
const salt = Buffer.concat([serverNonce, clientNonce]);
const s2c = hkdf(shared, salt, "AudioH/v10/server-to-client");
const c2s = hkdf(shared, salt, "AudioH/v10/client-to-server");

const connect = Buffer.alloc(12 + 65 + 16 + 16 + 4 + 1);
Buffer.from("AS2P_CONNECT").copy(connect, 0);
client.publicKey.copy(connect, 12);
serverNonce.copy(connect, 77);
clientNonce.copy(connect, 93);
connect.writeInt32LE(160000, 109);
connect[113] = 8;

const tick = 123456n;
const sendTs = 7890n;
const audioNonce = Buffer.alloc(12);
audioNonce.writeBigUInt64LE(tick, 4);
const audioAad = Buffer.alloc(26);
Buffer.from("AS2P_AUDIO").copy(audioAad, 0);
audioAad.writeBigUInt64LE(tick, 10);
audioAad.writeBigUInt64LE(sendTs, 18);
const audioCipher = gcm(s2c, audioNonce, audioAad, Buffer.from("opus-frame"));

const controlNonce = Buffer.from("202122232425262728292a2b", "hex");
const controlCipher = gcm(
  c2s,
  controlNonce,
  Buffer.from("AS2P_CTL2"),
  Buffer.from("AS2P_ALIVE")
);

const hkdfVector = {
  ikm: "0b".repeat(22),
  salt: "000102030405060708090a0b0c",
  info: "f0f1f2f3f4f5f6f7f8f9",
  okm: Buffer.from(
    crypto.hkdfSync(
      "sha256",
      Buffer.from("0b".repeat(22), "hex"),
      Buffer.from("000102030405060708090a0b0c", "hex"),
      Buffer.from("f0f1f2f3f4f5f6f7f8f9", "hex"),
      42
    )
  ).toString("hex"),
};

console.log(
  JSON.stringify(
    {
      hkdfVector,
      serverScalar: server.scalar.toString("hex"),
      serverPublic: server.publicKey.toString("hex"),
      clientScalar: client.scalar.toString("hex"),
      clientPublic: client.publicKey.toString("hex"),
      identityPublic: identityPoint.toString("hex"),
      serverNonce: serverNonce.toString("hex"),
      clientNonce: clientNonce.toString("hex"),
      shared: shared.toString("hex"),
      salt: salt.toString("hex"),
      s2c: s2c.toString("hex"),
      c2s: c2s.toString("hex"),
      offer: offer.toString("hex"),
      connect: connect.toString("hex"),
      tick: tick.toString(),
      sendTs: sendTs.toString(),
      audioAad: audioAad.toString("hex"),
      audioNonce: audioNonce.toString("hex"),
      audioPlaintext: Buffer.from("opus-frame").toString("hex"),
      audioCipher: audioCipher.toString("hex"),
      controlNonce: controlNonce.toString("hex"),
      controlCipher: controlCipher.toString("hex"),
      controlPlaintext: Buffer.from("AS2P_ALIVE").toString("hex"),
    },
    null,
    2
  )
);
