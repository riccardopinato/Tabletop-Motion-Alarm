#!/usr/bin/env python3
"""Regression tests for the signed-AAB custody decision."""
import unittest
from verify_play_artifact_custody import require_private_repository

EXPECTED = "riccardopinato/Tabletop-Motion-Alarm"
PRIVATE = {"full_name": EXPECTED, "private": True, "visibility": "private"}

class CustodyTests(unittest.TestCase):
    def test_exact_private_repository_is_allowed(self):
        require_private_repository(PRIVATE, EXPECTED)

    def test_missing_or_unexpected_identity_is_blocked(self):
        for candidate in ({}, [], {"message": "Not Found"},
                          PRIVATE | {"full_name": "other/Tabletop-Motion-Alarm"}):
            with self.subTest(candidate=candidate), self.assertRaises(ValueError):
                require_private_repository(candidate, EXPECTED)

    def test_public_internal_and_ambiguous_values_are_blocked(self):
        for candidate in (
            PRIVATE | {"visibility": "public", "private": False},
            PRIVATE | {"visibility": "internal"},
            PRIVATE | {"private": False},
            PRIVATE | {"private": "true"},
            {"full_name": EXPECTED, "visibility": "private"},
            {"full_name": EXPECTED, "private": True},
        ):
            with self.subTest(candidate=candidate), self.assertRaises(ValueError):
                require_private_repository(candidate, EXPECTED)

if __name__ == "__main__":
    unittest.main()
