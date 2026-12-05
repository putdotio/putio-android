#!/usr/bin/env python3
"""Check that the Data safety check rejects CSVs that would wipe or garble the Play answers."""

import contextlib
import io
import pathlib
import runpy
import tempfile
import unittest

checker = runpy.run_path(str(pathlib.Path(__file__).with_name("check-data-safety.py")))

HEADER = ("Question ID (machine readable),Response ID (machine readable),Response value,"
          "Answer requirement,Human-friendly question label")
ANSWER = ("PSL_DATA_COLLECTION_COLLECTS_PERSONAL_DATA,,TRUE,REQUIRED,"
          "Does your app collect or share any of the required user data types?")
DELETION_YES = "PSL_SUPPORT_DATA_DELETION_BY_USER,DATA_DELETION_YES,TRUE,SINGLE_CHOICE,Yes"
DELETION_NO = "PSL_SUPPORT_DATA_DELETION_BY_USER,DATA_DELETION_NO,TRUE,SINGLE_CHOICE,No"


def check(*lines):
    with tempfile.TemporaryDirectory() as directory:
        path = pathlib.Path(directory, "data-safety.csv")
        path.write_text("".join(f"{line}\n" for line in lines), encoding="utf-8")
        with contextlib.redirect_stderr(io.StringIO()):
            return checker["main"](str(path))


class DataSafetyCheckTest(unittest.TestCase):
    def test_accepts_answers_under_the_play_console_header(self):
        self.assertEqual(0, check(HEADER, ANSWER, DELETION_YES))

    def test_rejects_missing_answers_wrong_headers_and_contradictions(self):
        for lines in ((), (HEADER,), (ANSWER,), (HEADER.lower(), ANSWER),
                      (HEADER, DELETION_YES, DELETION_NO)):
            with self.subTest(lines=lines):
                self.assertEqual(1, check(*lines))


if __name__ == "__main__":
    unittest.main()
