package com.sonnik.topower

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PrivacyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun mergedPermissionsMatchTheBuild() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
        )
        val permissions = info.requestedPermissions.orEmpty().toSet()
        assertEquals(Flavor.GARMIN, android.Manifest.permission.INTERNET in permissions)
        assertEquals(Flavor.UPDATE_CHECKS, android.Manifest.permission.REQUEST_INSTALL_PACKAGES in permissions)
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test fun noPrivateDataIsIncludedInSystemBackupsOrTransfers() {
        val domains = setOf("root", "file", "database", "sharedpref", "external",
            "device_root", "device_file", "device_database", "device_sharedpref")
        val excluded = mutableMapOf<String, MutableSet<String>>()
        context.resources.getXml(R.xml.data_extraction_rules).use { xml ->
            var mode = ""
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG) continue
                when (xml.name) {
                    "cloud-backup", "device-transfer" -> mode = xml.name
                    "exclude" -> {
                        assertEquals(".", xml.getAttributeValue(null, "path"))
                        excluded.getOrPut(mode) { mutableSetOf() }.add(xml.getAttributeValue(null, "domain"))
                    }
                    else -> assertTrue(xml.name == "data-extraction-rules")
                }
            }
        }
        assertEquals(mapOf("cloud-backup" to domains, "device-transfer" to domains), excluded)
    }
}
