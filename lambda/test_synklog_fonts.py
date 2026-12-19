"""SYNKLOG Lambda 의 글꼴 로딩 확인. (Pillow 필요)

실행: python3 -m unittest discover -s lambda -p 'test_*.py'
"""
import os
import sys
import types
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
# 글꼴 확인에는 AWS 가 필요 없으므로 boto3 는 빈 모듈로 대신한다.
sys.modules.setdefault("boto3", types.SimpleNamespace(client=lambda *a, **k: None))

import synklog_function  # noqa: E402


class LoadFontTest(unittest.TestCase):

    def test_bold_is_actually_bold(self):
        self.assertEqual("Bold", synklog_function._load_font(52, bold=True).getname()[1])

    def test_regular_is_nanum_gothic(self):
        # 재배포 가능한(OFL) 나눔고딕만 쓴다. 다른 글꼴이 섞이면 실패한다.
        self.assertEqual(("Nanum Gothic", "Regular"), synklog_function._load_font(52).getname())

    def test_no_font_other_than_nanum_is_shipped(self):
        here = os.path.dirname(os.path.abspath(__file__))
        fonts = {f for f in os.listdir(here) if f.lower().endswith((".ttf", ".ttc", ".otf"))}
        self.assertEqual({"NanumGothic.ttc"}, fonts)

    def test_bold_font_file_is_in_repository(self):
        self.assertTrue(os.path.isfile(synklog_function.FONT_BOLD))


if __name__ == "__main__":
    unittest.main()
