package io.github.revocx35.telerouter.data

import android.Manifest
import android.app.Application
import android.content.Context
import android.telecom.TelecomManager
import androidx.test.core.app.ApplicationProvider
import io.github.revocx35.telerouter.core.CallContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PhoneCallsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val store = Store(context, object : Sealer {
        override fun seal(plain: String) = plain
        override fun open(sealed: String) = sealed
    })
    private val calls = PhoneCalls(context, store)
    private val telecom get() = shadowOf(context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager)
    private val dad = CallContact("p1", "Dad", "mobile", "+15550100")

    @Test fun withoutThePermissionItSaysWhatToDo() {
        assertTrue(calls.call(dad)!!.contains("allow"))
        assertTrue(telecom.allOutgoingCalls.isEmpty())
    }

    @Test fun dialsThroughAndroidsPhoneApp() {
        shadowOf(context).grantPermissions(Manifest.permission.CALL_PHONE)
        assertNotNull(calls.call(dad.copy(number = "*21*5550100#")))
        assertNull(calls.call(dad))
        assertEquals(listOf("tel:%2B15550100"), telecom.allOutgoingCalls.map { it.address.toString() })
    }

    @Test fun signOutKeepsTheListButAnotherServerDoesNotGetIt() {
        store.callContacts = listOf(dad)
        store.forget()
        assertEquals(listOf(dad), store.callContacts)
        store.forget(everything = true)
        assertTrue(store.callContacts.isEmpty())
    }
}
