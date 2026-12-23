package io.github.revocx35.telerouter

import android.content.ContentProviderOperation
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.revocx35.telerouter.core.CallContact
import io.github.revocx35.telerouter.data.PhoneCalls
import io.github.revocx35.telerouter.data.readPicked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Emulator only: its modem is simulated, on a real phone this would call the number. */
@RunWith(AndroidJUnit4::class)
class PhoneCallsDeviceTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val context = ins.targetContext

    private fun shell(cmd: String) = ParcelFileDescriptor.AutoCloseInputStream(ins.uiAutomation.executeShellCommand(cmd))
        .use { it.readBytes().decodeToString() }

    /** From the background (no activity open), as when "Hey Jarvis" was said with the screen off. */
    @Test fun dialsWithoutAnOpenActivity() {
        assumeTrue(android.os.Build.HARDWARE == "ranchu")
        ins.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.CALL_PHONE)
        val calls = PhoneCalls(context, context.app.store)
        assertNull(calls.call(CallContact("p1", "Test", "mobile", "+15550100")))
        var state = ""
        for (i in 1..40) {
            state = shell("dumpsys telephony.registry").lines().filter { "mCallState" in it }.joinToString()
            if ("mCallState=2" in state) break
            Thread.sleep(250)
        }
        shell("input keyevent KEYCODE_ENDCALL")
        assertTrue(state, "mCallState=2" in state)                 // off hook
    }

    @Test fun readsTheOnePickedNumber() {
        assumeTrue(android.os.Build.HARDWARE == "ranchu")
        ins.uiAutomation.adoptShellPermissionIdentity(android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.WRITE_CONTACTS)
        var raw: Uri? = null
        try {
            fun row(type: String) = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, type)
            val done = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build(),
                row(StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, "Test Person").build(),
                row(Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, "+1 (555) 01-00").withValue(Phone.TYPE, Phone.TYPE_MOBILE).build()))
            raw = done[0].uri
            val got = readPicked(context, done[2].uri!!)!!
            assertEquals(listOf("Test Person", "mobile", "+15550100"), listOf(got.name, got.numberType, got.number))
        } finally {
            raw?.let { context.contentResolver.delete(it, null, null) }
            ins.uiAutomation.dropShellPermissionIdentity()
        }
    }
}
