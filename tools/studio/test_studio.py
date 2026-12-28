import limits
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import project

class ProjectTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        for key in ('SCRIPT','CONFIG','GRADLE','EXTRA'):
            path = getattr(project,key)
            clone = Path(tmp.name)/path.name
            clone.write_bytes(path.read_bytes())
            override = patch.object(project,key,clone)
            override.start()
            self.addCleanup(override.stop)
        fake=patch.object(limits,'verify',return_value={})
        fake.start()
        self.addCleanup(fake.stop)
        self.data = project.read()

    def test_added_messages(self):
        m=dict(anchor='helloFree',role='Щедрый',side='after',text='И ещё $5')
        self.data['messages']=[m,dict(m,role='Балансирующий',text='Следующая реплика')]
        project.save(self.data)
        self.assertEqual(self.data['messages'],project.read()['messages'])
        code=project.EXTRA.read_text('utf-8')
        self.assertIn('helloFree.after',code)
        self.assertIn(r'И ещё \$5',code)
        self.assertLess(code.index('SpendingMode.FREE'),code.index('SpendingMode.BALANCED'))
        for invalid in [dict(m,text=' '),dict(m,role='Ответ'),dict(m,anchor='start')]:
            with self.assertRaises(ValueError):
                project.extra_source([invalid])

    def test_roundtrip(self):
        self.assertEqual(project.SCRIPT.read_text('utf-8'),project.generate(self.data))
        self.data.update(version='2.3.0-beta1',code=51,times={'eraseMs':400,'typingMs':0},
                         edits={'helloFree':'Хочу "$"\nЕщё \\ раз', 'roles':'', 'buyLarge':'Куплю за {сумма}'})
        project.save(self.data)
        loaded = project.read()
        for key in ['version','code','times','edits']:
            self.assertEqual(loaded[key],self.data[key])
        self.assertIn('fun roles() = ""',project.generate(loaded))
        self.assertIn(r'\"\$\"\nЕщё \\ раз',project.generate(loaded))
        self.assertIn('Куплю за ${p0}',project.generate(loaded))
        self.assertIn('eraseMs = 400L',project.generate(loaded))
        with self.assertRaises(ValueError):
            project.save(self.data)

    def test_no_partial_edits(self):
        for bad in [dict(version='2.2\nextra'),dict(code=0),dict(code=True),dict(edits={'take':'Да'}),
                    dict(times={'eraseMs':0}),dict(edits={'start':''}),dict(edits={'loanYes':'','loanNo':''}),
                    dict(edits={'helloFree':'{пароль}'}),dict(edits={'save':'${test()}'}),dict(edits={'???':'x'})]:
            with self.assertRaises(ValueError):
                project.save(dict(self.data,**bad))
            self.assertEqual(project.read(),self.data)

    def test_every_template_and_duration_is_used(self):
        code='\n'.join(path.read_text('utf-8') for path in
                       project.ROOT.glob('app/src/main/java/ru/rovno/finance/*.kt') if path!=project.SCRIPT)
        for key in [*project.CATALOG,*project.TIMES]:
            self.assertIn('Chat.'+key,code)

if __name__=='__main__':
    unittest.main()
