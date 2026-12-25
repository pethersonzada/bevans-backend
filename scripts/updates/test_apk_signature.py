import pathlib
import hashlib
import os
import subprocess
import tempfile
import unittest
import zipfile
from unittest.mock import patch
from publish import CERT, verify_apk_signature

class SignatureVerification(unittest.TestCase):
    def run_output(self, output):
        result=subprocess.CompletedProcess([],0,stdout=output)
        with patch('publish.require_apksigner',return_value=pathlib.Path('/usr/bin/apksigner')):
            with patch('publish.subprocess.run',return_value=result) as run:
                verify_apk_signature(pathlib.Path('/tmp/candidate.apk'))
                self.assertEqual(run.call_args.args[0][1:5],['verify','--print-certs','--min-sdk-version','28'])

    def test_single_expected_signer(self):
        self.run_output(('Signer #1 certificate SHA-256 digest: '+CERT+'\n').encode())

    def test_unexpected_multiple_or_missing_signers(self):
        correct=('Signer #1 certificate SHA-256 digest: '+CERT+'\n').encode()
        for output in (b'',b'Signer #1 certificate SHA-256 digest: '+b'0'*64+b'\n',
                       correct+b'Signer #2 certificate SHA-256 digest: '+b'0'*64+b'\n',
                       correct+correct,b'Signer #2 certificate SHA-256 digest: '+CERT.encode()+b'\n'):
            with self.subTest(output=output),self.assertRaises(ValueError):self.run_output(output)

    def test_signer_failure_timeout_or_missing_executable(self):
        for error in (subprocess.CalledProcessError(1,['apksigner']),subprocess.TimeoutExpired('apksigner',120)):
            with patch('publish.require_apksigner',return_value=pathlib.Path('/usr/bin/apksigner')):
                with patch('publish.subprocess.run',side_effect=error),self.assertRaises(type(error)):
                    verify_apk_signature(pathlib.Path('/tmp/candidate.apk'))
        with patch('publish.require_apksigner',side_effect=FileNotFoundError),self.assertRaises(FileNotFoundError):
            verify_apk_signature(pathlib.Path('/tmp/candidate.apk'))

@unittest.skipUnless(os.environ.get('BEVANS_TEST_REAL_APKSIGNER')=='1','requires Android apksigner')
class RealAndroidSignature(unittest.TestCase):
    def test_signed_unsigned_corrupt_and_wrong_certificate(self):
        with tempfile.TemporaryDirectory() as temp:
            root=pathlib.Path(temp)
            key=root/'fixture.jks'; apk=root/'fixture.apk'
            env={**os.environ,'BEVANS_TEST_PASSWORD':'fixture-only-pass'}
            subprocess.run(['keytool','-genkeypair','-keystore',str(key),'-storepass:env','BEVANS_TEST_PASSWORD',
                            '-keypass:env','BEVANS_TEST_PASSWORD','-alias','test','-dname','CN=Fixture',
                            '-keyalg','RSA','-keysize','2048','-validity','2'],check=True,env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            cert=subprocess.check_output(['keytool','-exportcert','-keystore',str(key),'-storepass:env','BEVANS_TEST_PASSWORD','-alias','test'],env=env)
            expected=hashlib.sha256(cert).hexdigest()
            manifest=root/'AndroidManifest.xml'
            manifest.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.fixture"><uses-sdk android:minSdkVersion="28"/><application android:label="Fixture"/></manifest>')
            subprocess.run(['/usr/bin/aapt','package','-f','-M',str(manifest),'-I',
                            '/usr/share/android-framework-res/framework-res.apk','-F',str(apk)],
                           check=True,stdout=subprocess.DEVNULL)
            with patch('publish.CERT',expected),self.assertRaises(subprocess.CalledProcessError):verify_apk_signature(apk)
            subprocess.run(['/usr/bin/apksigner','sign','--min-sdk-version','28','--ks',str(key),'--ks-key-alias','test',
                            '--ks-pass','env:BEVANS_TEST_PASSWORD','--key-pass','env:BEVANS_TEST_PASSWORD',str(apk)],
                           check=True,env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
            with patch('publish.CERT',expected):verify_apk_signature(apk)
            with patch('publish.CERT','0'*64),self.assertRaises(ValueError):verify_apk_signature(apk)
            with zipfile.ZipFile(apk,'a') as bundle:bundle.writestr('assets/added.txt','altered')
            with patch('publish.CERT',expected),self.assertRaises(subprocess.CalledProcessError):verify_apk_signature(apk)

if __name__=='__main__':unittest.main()
