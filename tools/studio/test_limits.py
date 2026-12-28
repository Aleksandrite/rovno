"""Integration tests with the actual Kotlin compiler and the preview JVM."""
import copy
import unittest
import limits
from studio import locate

class FormulaTests(unittest.TestCase):
    def check(self,body=None):
        config=copy.deepcopy(limits.DEFAULT)
        if body is not None:
            config['methods']['myDaily']=body
            config['bindings']['dailyLimit']='myDaily'
        sample=dict(periodDays=31,daysLeft=4,limit=15000,spent=28530.14,balance=60730.76,
                    reserves=0,averageSpend=4200,method=config['bindings']['dailyLimit'],slot='dailyLimit')
        return limits.verify(config,locate()[0],True,sample)

    def test_default_and_cap(self):
        self.assertEqual(self.check()['value'],'483.87')
        self.assertEqual(self.check('return balance')['value'],'15182.69')

    def test_type_check(self):
        with self.assertRaisesRegex(ValueError,'type mismatch'):
            self.check('return "text"')

    def test_isolation(self):
        for body in ['return java.io.File("test").length().toDouble()',
                     'return java.net.URL("https://example.invalid").port.toDouble()',
                     'return java.sql.DriverManager.getLoginTimeout().toDouble()',
                     'return this::class.hashCode().toDouble()',
                     'return balance.javaClass.name.length.toDouble()',
                     'while (true) {}','return System.nanoTime().toDouble()']:
            with self.subTest(body=body),self.assertRaisesRegex(ValueError,'Песочница|error:'):
                self.check(body)

    def test_runtime(self):
        result=self.check('return (periodDays / (daysLeft - daysLeft)).toDouble()')
        self.assertIn('fallback',result)
        self.assertEqual(result['value'],'483.87')

if __name__=='__main__':
    unittest.main()
