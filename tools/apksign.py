#!/usr/bin/env python3
"""给 APK 打 v2 签名（APK Signature Scheme v2），纯 Python，不依赖 JVM。

minSdk >= 24 时 Android 只认 v2 即可安装。

用法: python3 apksign.py <in.apk> <out.apk> <key.pem> <cert.pem>
"""
import hashlib
import struct
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

DIGEST_SHA256 = 0x0103   # SHA256_WITH_RSA_PKCS1_V1_5
SIG_RSA_PKCS1_SHA256 = 0x0103
V2_BLOCK_ID = 0x7109871A
MAGIC = b"APK Sig Block 42"
CHUNK = 1048576


def lp(b):
    return struct.pack("<I", len(b)) + b


def u32(v):
    return struct.pack("<I", v)


def u64(v):
    return struct.pack("<Q", v)


def find_eocd(data):
    sig = b"PK\x05\x06"
    start = len(data) - 22
    for i in range(start, max(-1, start - 65536), -1):
        if data[i:i + 4] == sig:
            return i
    raise RuntimeError("EOCD not found")


def content_digest(sections):
    """分块 SHA-256：每块 0xa5 + u32(块长) + 数据；
    顶层 0x5a + u32(块数) + 各块摘要（已用 apksigner 校验反推确认）。"""
    digests = []
    for sec in sections:
        for i in range(0, len(sec), CHUNK):
            chunk = sec[i:i + CHUNK]
            digests.append(hashlib.sha256(b"\xa5" + u32(len(chunk)) + chunk).digest())
    return hashlib.sha256(b"\x5a" + u32(len(digests)) + b"".join(digests)).digest()


def build_v2_block(key, cert_der, digest):
    pub = key.public_key().public_bytes(
        serialization.Encoding.DER,
        serialization.PublicFormat.SubjectPublicKeyInfo)

    # signed data = digests | certificates | additional attributes
    signed_data = (
        lp(lp(u32(DIGEST_SHA256) + lp(digest)))
        + lp(lp(cert_der))
        + lp(b"")
    )
    signature = key.sign(signed_data, padding.PKCS1v15(), hashes.SHA256())

    signatures = lp(u32(SIG_RSA_PKCS1_SHA256) + lp(signature))
    signer = lp(signed_data) + lp(signatures) + lp(pub)

    value = lp(lp(signer))
    pair = u64(len(value) + 4) + u32(V2_BLOCK_ID) + value
    size = len(pair) + 8 + len(MAGIC)
    return u64(size) + pair + u64(size) + MAGIC


def sign(src, dst, key, cert):
    data = open(src, "rb").read()
    cert_der = cert.public_bytes(serialization.Encoding.DER)

    eocd = find_eocd(data)
    cd_size = struct.unpack("<I", data[eocd + 12:eocd + 16])[0]
    cd_off = struct.unpack("<I", data[eocd + 16:eocd + 20])[0]
    if cd_off + cd_size != eocd:
        raise RuntimeError("unexpected zip layout")

    section1 = data[:cd_off]
    section2 = data[cd_off:cd_off + cd_size]
    section3 = data[eocd:]

    # v2 规范：内容摘要覆盖「中央目录 + EOCD」，签名块本身不计入
    digest = content_digest([section1, section2, section3])
    block = build_v2_block(key, cert_der, digest)

    out = bytearray(section1)
    out += block
    out += section2
    eocd_out = bytearray(section3)
    struct.pack_into("<I", eocd_out, 16, cd_off + len(block))
    out += eocd_out

    with open(dst, "wb") as f:
        f.write(out)
    print("signed ->", dst, len(out), "bytes")
    print("v2 content digest:", digest.hex())
    return dst


if __name__ == "__main__":
    src, dst, kp, cp = sys.argv[1:5]
    k = serialization.load_pem_private_key(open(kp, "rb").read(), password=None)
    c = x509.load_pem_x509_certificate(open(cp, "rb").read())
    sign(src, dst, k, c)
