import unittest
from triage_plan_probe import SCENARIOS, validate, query


class TriageValidationTest(unittest.TestCase):
    def setUp(self):
        self.results = [dict(scenario=name,variant=variant,rows=[] if name=='huge_age' else [dict(id='first'),dict(id='second')])
                        for name in SCENARIOS for variant in ('numeric','cutoff')]

    def test_accepts_complete_equal_matrix(self):
        validate(self.results)

    def test_rejects_missing_or_duplicate_sample(self):
        with self.assertRaises(AssertionError):
            validate(self.results[:-1])
        self.results[-1] = self.results[0]
        with self.assertRaises(AssertionError):
            validate(self.results)

    def test_rejects_different_order_even_with_same_rows(self):
        self.results[1]['rows'].reverse()
        with self.assertRaises(AssertionError):
            validate(self.results)

    def test_rejects_empty_coverage_or_exceeded_limit(self):
        self.results[0]['rows'] = []
        self.results[1]['rows'] = []
        with self.assertRaises(AssertionError):
            validate(self.results)
        self.results[0]['rows'] = self.results[1]['rows'] = [dict(id='row')]*101
        with self.assertRaises(AssertionError):
            validate(self.results)

    def test_cutoff_variant_keeps_numeric_fallback_for_extreme_threshold(self):
        self.assertEqual(query(SCENARIOS['huge_age'],'numeric'),query(SCENARIOS['huge_age'],'cutoff'))
        self.assertNotIn('extract(epoch',query(SCENARIOS['rare_aged'],'cutoff').split(' where ')[1])


if __name__ == '__main__':
    unittest.main()
