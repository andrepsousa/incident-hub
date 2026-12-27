"""Regression checks for the plan experiment's result validation, without PostgreSQL."""
import copy
import unittest
from report_plan_probe import QUERIES, validate


class PlanValidationTest(unittest.TestCase):
    def setUp(self):
        self.results = [dict(stage=stage, scenario=name,
                             rows=[dict(status='OPEN', severity='P2_HIGH', amount=(
                                 100000 if name == 'unfiltered' else 50000 if name == 'common_service' else 8))],
                             plan=[{'Plan': {'Node Type': 'Aggregate', 'Plans': [
                                 {'Node Type': 'Bitmap Index Scan', 'Index Name': 'probe_service_created'}]}}])
                        for stage in ('baseline', 'candidate') for name in QUERIES]

    def test_accepts_complete_equal_matrix(self):
        validate(self.results)

    def test_rejects_missing_or_duplicate_scenario(self):
        with self.assertRaises(AssertionError):
            validate(self.results[:-1])
        self.results[-1] = copy.deepcopy(self.results[0])
        with self.assertRaises(AssertionError):
            validate(self.results)

    def test_rejects_changed_aggregate(self):
        self.results[-1]['rows'][0]['amount'] -= 1
        with self.assertRaises(AssertionError):
            validate(self.results)

    def test_rejects_wrong_fixture_cardinality_even_if_both_stages_agree(self):
        for result in self.results:
            if result['scenario'] == 'common_service':
                result['rows'][0]['amount'] = 1
        with self.assertRaises(AssertionError):
            validate(self.results)

    def test_rejects_missing_selective_index(self):
        for result in self.results:
            result['plan'][0]['Plan']['Plans'] = []
        with self.assertRaises(AssertionError):
            validate(self.results)


if __name__ == '__main__':
    unittest.main()
