#!/usr/bin/env python3
"""生成 APK 自签名密钥（RSA 2048，10 年有效期）。

用法：
    python3 tools/genkey.py [输出目录]
    # 默认输出到 ~/.ninebot-widget-signing/（项目外，防误提交）

产出：
    <输出目录>/key.pem    私钥（PKCS#8 PEM）
    <输出目录>/cert.pem   自签名证书

注意：Android 要求同一个 App 的所有版本用同一把密钥签名，
否则用户升级时会报「应用未安装」。请妥善备份这个目录。
"""
import datetime
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID

VALID_DAYS = 3650          # 10 年
KEY_SIZE = 2048


def main(out_dir: str = None) -> None:
    if out_dir is None:
        out_dir = os.path.join(os.path.expanduser("~"), ".ninebot-widget-signing")
    key = rsa.generate_private_key(public_exponent=65537, key_size=KEY_SIZE)

    name = x509.Name([
        x509.NameAttribute(NameOID.COMMON_NAME, "ninebot-widget"),
        x509.NameAttribute(NameOID.ORGANIZATION_NAME, "ninebot-widget"),
        x509.NameAttribute(NameOID.COUNTRY_NAME, "CN"),
    ])

    now = datetime.datetime.now(datetime.timezone.utc)
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(x509.random_serial_number())
        .not_valid_before(now - datetime.timedelta(days=1))
        .not_valid_after(now + datetime.timedelta(days=VALID_DAYS))
        .add_extension(x509.BasicConstraints(ca=True, path_length=None), critical=True)
        .sign(key, hashes.SHA256())
    )

    os.makedirs(out_dir, exist_ok=True)
    key_path = os.path.join(out_dir, "key.pem")
    cert_path = os.path.join(out_dir, "cert.pem")

    with open(key_path, "wb") as f:
        f.write(key.private_bytes(
            serialization.Encoding.PEM,
            serialization.PrivateFormat.PKCS8,
            serialization.NoEncryption(),
        ))
    with open(cert_path, "wb") as f:
        f.write(cert.public_bytes(serialization.Encoding.PEM))

    print(f"密钥已生成：{key_path}")
    print(f"证书已生成：{cert_path}")
    print()
    print("⚠️  请备份这个目录，丢失后无法覆盖安装已发布的版本。")
    print("⚠️  千万别把它放进代码仓库（.gitignore 已排除 keys/ 和 *.pem）。")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "keys")
