import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PYTHON = ROOT / 'app' / 'src' / 'main' / 'python'
sys.path.insert(0, str(PYTHON))
from heplus_android import run_source, check_source

class AndroidBridgeTests(unittest.TestCase):
    def test_output(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(run_source('show("hello")!', d), 'hello\n')
    def test_variables_and_math(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(run_source(':: x = 4!\nshow(x * 3)!', d), '12\n')
    def test_askin_input(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertEqual(run_source(':: name = askin("Name: ")!\nshow("Hi " ++ name)!', d, "Ada\n"), 'Name: Hi Ada\n')
    def test_syntax_check(self):
        self.assertTrue(check_source('show(2 + 3)!').startswith('Syntax OK'))
    def test_invalid_syntax_reported(self):
        with tempfile.TemporaryDirectory() as d:
            self.assertIn('He+ error:', run_source('show(!!!)!', d))

if __name__ == '__main__':
    unittest.main()
