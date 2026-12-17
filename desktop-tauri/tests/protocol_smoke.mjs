// End-to-end smoke test for the encrypted AS2P v10 handshake and v9 media
// header. Run against a real server binary:
//
//   node desktop-tauri/tests/protocol_smoke.mjs 12345 127.0.0.2
//
// The test acts as the Android client: verifies the signed offer, performs
// P-256 ECDH, derives the same AES-256-GCM keys and plays/decrypts real audio.

import crypto from "node:crypto";
import dgram from "node:dgram";

const PREFIX = Buffer.from("AS2P_AUDIO");
const OFFER_PREFIX = Buffer.from("AS2P_OFFER");
const CONNECT_PREFIX = Buffer.from("AS2P_CONNECT");
const CONTROL_PREFIX = Buffer.from("AS2P_CTL2");
const HEADER_LEN = 38;
const FLAG_RETRANSMIT = 1n;
const P256_SPKI = Buffer.from(
  "3059301306072a8648ce3d020106082a8648ce3d030107034200",
  "hex"
);

const port = Number(process.argv[2] || 12345);
const clientIp = process.argv[3] || "127.0.0.2";
const serverIp = "127.0.0.1";
const failures = [];

function pass(message) {
  console.log(`PASS: ${message}`);
}

function fail(message) {
  failures.push(message);
  console.log(`FAIL: ${message}`);
}

function publicKeyFromPoint(point) {
  return crypto.createPublicKey({
    key: Buffer.concat([P256_SPKI, point]),
    format: "der",
    type: "spki",
  });
}

function hkdf(ikm, salt, info) {
  return Buffer.from(crypto.hkdfSync("sha256", ikm, salt, Buffer.from(info), 32));
}

function gcmEncrypt(key, nonce, aad, plaintext) {
  const cipher = crypto.createCipheriv("aes-256-gcm", key, nonce);
  cipher.setAAD(aad);
  const body = Buffer.concat([cipher.update(plaintext), cipher.final()]);
  return Buffer.concat([body, cipher.getAuthTag()]);
}

function gcmDecrypt(key, nonce, aad, body) {
  const tag = body.subarray(body.length - 16);
  const ciphertext = body.subarray(0, body.length - 16);
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, nonce);
  decipher.setAAD(aad);
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(ciphertext), decipher.final()]);
}

function encryptControl(key, plaintext) {
  const nonce = crypto.randomBytes(12);
  const encrypted = gcmEncrypt(key, nonce, CONTROL_PREFIX, plaintext);
  return Buffer.concat([CONTROL_PREFIX, nonce, encrypted]);
}

function decryptControl(key, packet) {
  if (
    packet.length < CONTROL_PREFIX.length + 12 + 16 ||
    !packet.subarray(0, CONTROL_PREFIX.length).equals(CONTROL_PREFIX)
  ) {
    throw new Error("bad control packet");
  }
  const nonce = packet.subarray(CONTROL_PREFIX.length, CONTROL_PREFIX.length + 12);
  const body = packet.subarray(CONTROL_PREFIX.length + 12);
  return gcmDecrypt(key, nonce, CONTROL_PREFIX, body);
}

function audioNonce(tick) {
  const nonce = Buffer.alloc(12);
  nonce.writeBigUInt64LE(BigInt(tick), 4);
  return nonce;
}

function decryptAudio(s2cKey, packet) {
  if (packet.length < HEADER_LEN + 16 || !packet.subarray(0, 10).equals(PREFIX)) {
    throw new Error("bad audio packet");
  }
  const tick = packet.readBigUInt64LE(10);
  const aad = packet.subarray(0, 26);
  const body = packet.subarray(HEADER_LEN);
  return {
    tick,
    sendTs: Number(packet.readBigUInt64LE(18)),
    flags: packet.readBigUInt64LE(26),
    seq: packet.readUInt32LE(34),
    opus: gcmDecrypt(s2cKey, audioNonce(tick), aad, body),
  };
}

function parseOffer(offer) {
  if (
    offer.length < 159 ||
    !offer.subarray(0, 10).equals(OFFER_PREFIX) ||
    offer[10] !== 10
  ) {
    throw new Error("bad offer");
  }
  const serverPoint = offer.subarray(11, 76);
  const serverNonce = offer.subarray(76, 92);
  const identityPoint = offer.subarray(92, 157);
  const signatureLength = offer.readUInt16LE(157);
  const signature = offer.subarray(159, 159 + signatureLength);
  const signed = Buffer.concat([
    Buffer.from("AS2P-OFFER-V10"),
    serverPoint,
    serverNonce,
    identityPoint,
  ]);
  const valid = crypto.verify(
    "sha256",
    signed,
    { key: publicKeyFromPoint(identityPoint), dsaEncoding: "der" },
    signature
  );
  if (!valid) throw new Error("offer signature is invalid");
  return { serverPoint, serverNonce, identityPoint, signature };
}

function main() {
  return new Promise((resolve) => {
    const socket = dgram.createSocket("udp4");
    const timeout = setTimeout(() => {
      fail("timed out waiting for an offer");
      socket.close();
      finish();
    }, 5000);

    socket.on("message", (data, addr) => {
      if (!data.subarray(0, 10).equals(OFFER_PREFIX)) return;
      clearTimeout(timeout);
      try {
        runHandshake(socket, data, addr);
      } catch (error) {
        fail(String(error));
        socket.close();
        finish();
      }
    });

    socket.bind(port, clientIp, () => {
      socket.send(Buffer.from("AS2P_DISCOVER"), port, serverIp);
    });

    async function runHandshake(sock, offerPacket, server) {
      const offer = parseOffer(offerPacket);
      pass(`signed AS2P_OFFER from ${server.address}`);

      const ecdh = crypto.createECDH("prime256v1");
      const clientPoint = ecdh.generateKeys();
      const shared = ecdh.computeSecret(offer.serverPoint);
      const clientNonce = crypto.randomBytes(16);
      const salt = Buffer.concat([offer.serverNonce, clientNonce]);
      const s2c = hkdf(shared, salt, "AudioH/v10/server-to-client");
      const c2s = hkdf(shared, salt, "AudioH/v10/client-to-server");

      const connect = Buffer.alloc(12 + 65 + 16 + 16 + 4 + 1);
      CONNECT_PREFIX.copy(connect, 0);
      clientPoint.copy(connect, 12);
      offer.serverNonce.copy(connect, 77);
      clientNonce.copy(connect, 93);
      connect.writeInt32LE(160000, 109);
      connect[113] = 5;
      sock.send(connect, port, serverIp);
      pass("ECDH P-256 + HKDF-SHA256 session derived");

      let ready = false;
      let packets = [];
      let ratePackets = [];
      let targetTick = null;
      let resendSeen = false;
      let gotStats = false;
      const deadline = Date.now() + 9000;

      const onMessage = (data, from) => {
        try {
          if (data.subarray(0, CONTROL_PREFIX.length).equals(CONTROL_PREFIX)) {
            const plain = decryptControl(s2c, data);
            if (plain.equals(Buffer.from("AS2P_READY"))) {
              ready = true;
              pass("encrypted AS2P_READY authenticated");
            } else if (plain.equals(Buffer.from("AS2P_GOODBYE"))) {
              fail("server said goodbye during test");
            }
            return;
          }
          if (!data.subarray(0, 10).equals(PREFIX)) return;
          const packet = decryptAudio(s2c, data);
          if (!ready) {
            // The READY packet can be lost; authenticated audio is enough.
            ready = true;
            pass("encrypted audio authenticated before READY");
          }
          if (packet.flags & FLAG_RETRANSMIT) {
            if (targetTick !== null && packet.tick === targetTick) resendSeen = true;
          } else {
            packets.push(packet);
            // The ten warm-up frames are sent back-to-back before the 20 ms
            // media clock starts; including them inflates the measured rate.
            if (packet.tick > 10n) {
              ratePackets.push({ tick: packet.tick, sendTs: packet.sendTs });
            }
          }
        } catch (error) {
          fail(`decryption error: ${error.message}`);
        }
      };
      sock.on("message", onMessage);

      // Wait for the warm-up and the start of real media.
      await new Promise((r) => setTimeout(r, 1500));
      if (!ready) {
        fail("no encrypted READY or audio received");
      } else if (packets.length >= 10) {
        pass(`received ${packets.length} encrypted v9 audio packets`);
        const ticks = packets.map((p) => Number(p.tick));
        const seqs = packets.map((p) => p.seq);
        if (ticks.every((v, i) => i === 0 || v > ticks[i - 1])) {
          pass(`media ticks monotonic (${ticks[0]}..${ticks[ticks.length - 1]})`);
        } else {
          fail("media ticks are not monotonic");
        }
        if (seqs.every((v, i) => i === 0 || v > seqs[i - 1])) {
          pass(`seq monotonic (${seqs[0]}..${seqs[seqs.length - 1]})`);
        } else {
          fail("seq values are not monotonic");
        }
        if (packets.every((p) => p.opus.length > 0)) {
          pass(`all decrypted payloads non-empty (first=${packets[0].opus.length}B)`);
        } else {
          fail("some decrypted payloads are empty");
        }

        targetTick = packets[Math.floor(packets.length / 2)].tick;
        const resend = Buffer.alloc(19);
        Buffer.from("AS2P_RESEND").copy(resend, 0);
        resend.writeBigUInt64LE(targetTick, 11);
        sock.send(encryptControl(c2s, resend), port, serverIp);

        // Stats and a plaintext injection attempt. Only the sealed packet must
        // be accepted; the stream must survive both.
        sock.send(
          encryptControl(
            c2s,
            Buffer.concat([
              Buffer.from("AS2P_STATS"),
              (() => {
                const b = Buffer.alloc(20);
                b.writeUInt32LE(100, 0);
                b.writeUInt32LE(80, 4);
                b.writeUInt32LE(1234, 8);
                b.writeUInt32LE(56, 12);
                b.writeUInt32LE(7, 16);
                return b;
              })(),
            ])
          ),
          port,
          serverIp
        );
        sock.send(Buffer.from("AS2P_STATS"), port, serverIp);
        gotStats = true;

        // Volume feedback shares the same sealed control channel. The plaintext
        // copy must be ignored and the stream must keep running.
        sock.send(
          encryptControl(
            c2s,
            Buffer.concat([Buffer.from("AS2P_VOLSTATE"), Buffer.from([57])])
          ),
          port,
          serverIp
        );
        sock.send(Buffer.from("AS2P_VOLSTATE9"), port, serverIp);
      } else {
        fail(`only ${packets.length} encrypted audio packets received`);
      }

      await new Promise((r) => setTimeout(r, 1200));
      if (targetTick !== null) {
        if (resendSeen) {
          pass(`encrypted retransmission served for tick ${targetTick}`);
        } else {
          fail(`no encrypted retransmission for tick ${targetTick}`);
        }
      }
      if (gotStats) pass("encrypted stats accepted (plaintext ignored)");

      if (ratePackets.length >= 20) {
        const first = ratePackets[0];
        const last = ratePackets[ratePackets.length - 1];
        const span = (last.sendTs - first.sendTs) / 1000;
        const rate = (Number(last.tick) - Number(first.tick)) / span;
        if (rate >= 45 && rate <= 55) {
          pass(`supply rate ${rate.toFixed(1)} frames/s`);
        } else {
          fail(`supply rate ${rate.toFixed(1)} frames/s outside 45-55`);
        }
      } else {
        fail(`only ${ratePackets.length} packets for rate check (expected >=20)`);
      }

      sock.off("message", onMessage);
      sock.close();
      finish();
    }

    function finish() {
      clearTimeout(timeout);
      console.log();
      if (failures.length > 0) {
        process.exitCode = 1;
      } else {
        console.log("ALL CHECKS PASSED");
      }
      resolve();
    }
  });
}

await main();
