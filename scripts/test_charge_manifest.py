"""Release checks follow the compiled admin metadata even after resource shrinking."""
import unittest
from unittest.mock import patch

import comprobar_apk


class ChargeManifestTest(unittest.TestCase):
    def setUp(self):
        self.monitor = '''A: android:name="com.andrerinas.openheadunit.tabruta.ChargeService"
        A: android:exported(0x01010010)=(type 0x12)0x0
        A: android:foregroundServiceType(0x01010599)=(type 0x11)0x10
        '''
        self.admin = '''A: android:name="com.andrerinas.openheadunit.app.ScreenOffAdminReceiver"
        A: android:permission="android.permission.BIND_DEVICE_ADMIN"
        E: meta-data
            A: android:name(0x01010003)="android.app.device_admin"
            A: android:resource(0x01010025)=@0x7f170003
        '''
        self.table = "    resource 0x7f170003 xml/screen_off_admin\n      () (file) res/1K.xml type=XML\n"
        self.policy = "E: device-admin (line=2)\n    E: uses-policies (line=3)\n      E: force-lock (line=4)\n"

    def check(self):
        with patch.object(comprobar_apk, "tool", side_effect=[self.table, self.policy]) as call:
            comprobar_apk.check_charge("app.apk", [self.monitor, self.admin])
            call.assert_called_with("aapt", "dump", "xmltree", "app.apk", "res/1K.xml")

    def test_release_resource_path(self):
        self.check()

    def test_additional_admin_policy_fails(self):
        self.policy += "      E: reset-password (line=5)\n"
        with self.assertRaises(ValueError):
            self.check()

    def test_different_admin_resource_fails(self):
        self.admin = self.admin.replace("0x7f170003", "0x7f170004")
        with self.assertRaises(ValueError):
            self.check()

    def test_unprotected_admin_fails(self):
        self.admin = self.admin.replace("android.permission.BIND_DEVICE_ADMIN", "")
        with self.assertRaises(ValueError):
            self.check()

    def test_external_access_to_power_service_fails(self):
        self.monitor = self.monitor.replace("0x12)0x0", "0x12)0xffffffff")
        with self.assertRaises(ValueError):
            self.check()

    def test_microphone_in_standby_service_fails(self):
        self.monitor = self.monitor.replace("0x11)0x10", "0x11)0x90")
        with self.assertRaises(ValueError):
            self.check()
