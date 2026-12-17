#!/usr/bin/env python3
"""Reject public/unknown custody before any Play upload-key material is used."""
import json
import sys


def require_private_repository(metadata, expected_repository):
    if (not isinstance(metadata, dict)
            or metadata.get("full_name") != expected_repository
            or metadata.get("visibility") != "private"
            or metadata.get("private") is not True):
        raise ValueError("Signed commercial artifacts require an approved private destination")


def main():
    if len(sys.argv) != 2:
        raise SystemExit("Expected the canonical repository full name")
    try:
        require_private_repository(json.load(sys.stdin), sys.argv[1])
    except ValueError as exc:
        raise SystemExit(f"Commercial custody blocked: {exc}") from None
    print("Private repository visibility confirmed (owner ACL approval separate)")


if __name__ == "__main__":
    main()
