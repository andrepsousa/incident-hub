import unittest
from index_write_probe import validate


class WriteValidationTest(unittest.TestCase):
    def setUp(self):
        self.payload = dict(equalRows=True, stats={
            stage: dict(logged=True, rows=10000, updatedRows=100, tableBytes=2000,
                        indexesBytes=1000 if stage == 'baseline' else 1500)
            for stage in ('baseline', 'candidate')}, plans=[
                dict(stage=stage, operation=operation, plan=[{'Plan': {'WAL Bytes': 100}}])
                for stage in ('baseline', 'candidate') for operation in ('insert', 'update')])
        self.cleanup = dict(schemaRemoved=True)

    def test_accepts_equal_logged_writes_and_cleanup(self):
        validate(self.payload, self.cleanup)

    def test_rejects_missing_cleanup(self):
        with self.assertRaises(AssertionError):
            validate(self.payload, dict(schemaRemoved=False))

    def test_rejects_different_data(self):
        self.payload['equalRows'] = False
        with self.assertRaises(AssertionError):
            validate(self.payload, self.cleanup)

    def test_rejects_unlogged_or_wrong_cardinality(self):
        self.payload['stats']['candidate']['logged'] = False
        with self.assertRaises(AssertionError):
            validate(self.payload, self.cleanup)
        self.payload['stats']['candidate']['logged'] = True
        self.payload['stats']['candidate']['updatedRows'] = 0
        with self.assertRaises(AssertionError):
            validate(self.payload, self.cleanup)

    def test_rejects_missing_wal(self):
        self.payload['plans'][0]['plan'][0]['Plan']['WAL Bytes'] = 0
        with self.assertRaises(AssertionError):
            validate(self.payload, self.cleanup)

    def test_rejects_duplicate_operation(self):
        self.payload['plans'][-1] = self.payload['plans'][0]
        with self.assertRaises(AssertionError):
            validate(self.payload, self.cleanup)


if __name__ == '__main__':
    unittest.main()
