"""Run the version floor against real, isolated Git repositories."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from check_version_floor import VersionError, name_tuple, parse_version, validate


class VersionFloorTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.cwd = Path.cwd()
        os.chdir(self.temp.name)
        self.addCleanup(self.temp.cleanup)
        self.addCleanup(os.chdir, self.cwd)
        self.git('init', '-q', '-b', 'integration')
        self.git('config', 'user.email', 'test@example.invalid')
        self.git('config', 'user.name', 'test')
        Path('app').mkdir()
        self.old = self.commit(25, '1.0.5')
        self.git('update-ref', 'refs/remotes/origin/main', self.old)
        self.git('tag', 'v1.0.5', self.old)
        self.head = self.commit(26, '1.0.6')
        self.git('update-ref', 'refs/remotes/origin/integration', self.head)

    def git(self, *args):
        return subprocess.check_output(['git', *args], text=True).strip()

    def commit(self, code, name):
        Path('app/build.gradle').write_text(f"versionCode {code}\nversionName '{name}'\n")
        self.git('add', '.')
        self.git('commit', '-qm', name)
        return self.git('rev-parse', 'HEAD')

    def competitor(self, code, name):
        self.git('checkout', '-q', '--detach', self.old)
        sha = self.commit(code, name)
        self.git('update-ref', 'refs/remotes/origin/other', sha)
        self.git('checkout', '-q', 'integration')
        return sha

    def check(self):
        validate('refs/heads/integration')

    def test_pass_and_identical_commit(self):
        self.check()
        self.git('update-ref', 'refs/remotes/origin/same', self.head)
        self.git('tag', 'v1.0.6', self.head)
        self.check()

    def test_same_code_different_commit(self):
        self.competitor(26, '1.0.4')
        with self.assertRaises(VersionError): self.check()

    def test_same_name_different_commit(self):
        self.competitor(24, '1.0.6')
        with self.assertRaises(VersionError): self.check()

    def test_higher_tag_without_branch(self):
        sha = self.competitor(27, '1.0.7')
        self.git('tag', '-a', 'v1.0.7', '-m', 'release', sha)
        self.git('update-ref', '-d', 'refs/remotes/origin/other')
        with self.assertRaises(VersionError): self.check()

    def test_stale_checkout(self):
        self.git('update-ref', 'refs/remotes/origin/integration', self.old)
        with self.assertRaises(VersionError): self.check()

    def test_parent_floor(self):
        new = self.commit(25, '1.0.7')
        self.git('update-ref', 'refs/remotes/origin/integration', new)
        with self.assertRaises(VersionError): self.check()

    def test_bad_tag_on_head(self):
        self.git('tag', 'v1.0.9', self.head)
        with self.assertRaises(VersionError): self.check()

    def test_malformed_versions(self):
        for source in ['versionCode 0\nversionName "1.0"',
                       'versionCode 1\nversionName "01.0"',
                       'versionCode 1\nversionCode 2\nversionName "1.0"']:
            with self.assertRaises(VersionError): parse_version(source)
        self.assertGreater(name_tuple('1.0.10'), name_tuple('1.0.9'))
        self.assertEqual(name_tuple('1.0'), name_tuple('1.0.0'))


if __name__ == '__main__':
    unittest.main()
