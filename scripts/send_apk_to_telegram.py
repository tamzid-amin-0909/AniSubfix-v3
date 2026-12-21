#!/usr/bin/env python3
"""Upload an Android APK to Telegram using environment variables only.

Required environment variables:
  TELEGRAM_BOT_TOKEN  - Bot token from @BotFather
  TELEGRAM_CHAT_ID    - Target chat or user ID

Usage:
  python3 scripts/send_apk_to_telegram.py [path/to/app.apk]
"""

import os
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path


def build_multipart_body(fields: dict[str, str], file_field: str, file_path: Path) -> tuple[bytes, str]:
    boundary = f"----AniLabBoundary{uuid.uuid4().hex}"
    chunks: list[bytes] = []

    for name, value in fields.items():
        chunks.append(f"--{boundary}\r\n".encode("utf-8"))
        chunks.append(f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode("utf-8"))
        chunks.append(f"{value}\r\n".encode("utf-8"))

    file_bytes = file_path.read_bytes()
    chunks.append(f"--{boundary}\r\n".encode("utf-8"))
    chunks.append(
        f'Content-Disposition: form-data; name="{file_field}"; filename="{file_path.name}"\r\n'.encode("utf-8")
    )
    chunks.append(b"Content-Type: application/vnd.android.package-archive\r\n\r\n")
    chunks.append(file_bytes)
    chunks.append(f"\r\n--{boundary}--\r\n".encode("utf-8"))

    return b"".join(chunks), f"multipart/form-data; boundary={boundary}"


def main() -> int:
    bot_token = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
    chat_id = os.environ.get("TELEGRAM_CHAT_ID", "").strip()
    if not bot_token or not chat_id:
        print("Error: TELEGRAM_BOT_TOKEN and TELEGRAM_CHAT_ID must be set in the environment.", file=sys.stderr)
        return 1

    apk_arg = sys.argv[1] if len(sys.argv) > 1 else "app/build/outputs/apk/release/app-release.apk"
    apk_path = Path(apk_arg)
    if not apk_path.is_file():
        print(f"Error: APK not found at {apk_path}", file=sys.stderr)
        return 1

    url = f"https://api.telegram.org/bot{bot_token}/sendDocument"
    body, content_type = build_multipart_body(
        fields={
            "chat_id": chat_id,
            "caption": f"{apk_path.name} ({apk_path.stat().st_size / (1024 * 1024):.1f} MB)",
        },
        file_field="document",
        file_path=apk_path,
    )

    req = urllib.request.Request(
        url,
        data=body,
        headers={"Content-Type": content_type, "User-Agent": "AniLab-APK-Uploader/1.0"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            print(f"Uploaded {apk_path.name} (HTTP {resp.status})")
            return 0
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")
        print(f"Telegram upload failed (HTTP {err.code}): {detail}", file=sys.stderr)
        return 1
    except urllib.error.URLError as err:
        print(f"Network error uploading to Telegram: {err.reason}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
