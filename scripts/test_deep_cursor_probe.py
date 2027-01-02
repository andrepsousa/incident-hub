import unittest
from deep_cursor_probe import DEPTHS, validate

class DeepCursorValidationTest(unittest.TestCase):
    def setUp(self):
        self.results=[dict(stage=s,depth=d,variant=v,rows=list(range(21))) for s in ('baseline','candidate') for d in DEPTHS for v in ('offset','cursor')]
    def test_equal_matrix(self):
        validate(self.results)
    def test_missing_plan(self):
        with self.assertRaises(AssertionError): validate(self.results[:-1])
    def test_wrong_order(self):
        self.results[1]['rows'].reverse()
        with self.assertRaises(AssertionError): validate(self.results)
    def test_missing_lookahead(self):
        self.results[0]['rows']=self.results[1]['rows']=list(range(20))
        with self.assertRaises(AssertionError): validate(self.results)
