package io.github.revocx35.telerouter.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import io.github.revocx35.telerouter.assist.Dialer
import io.github.revocx35.telerouter.core.CallContact

/** Normal calls from the phone's SIM to the people picked in "This phone → Phone calls". */
class PhoneCalls(private val context: Context, private val store: Store) : Dialer {
    override val contacts get() = store.callContacts

    val allowed get() = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    override fun call(contact: CallContact): String? {
        if (!allowed) return "phone calls aren't allowed yet: open the telerouter app, This phone, Phone calls, and allow them"
        val number = CallContact.cleanNumber(contact.number) ?: return "the saved number can't be dialled"
        return try {
            // Android's own phone app takes over from here, also over the lock screen
            context.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), Bundle())
            null
        } catch (e: SecurityException) {
            "Android didn't allow the call"
        } catch (e: RuntimeException) {
            "the phone couldn't start the call"
        }
    }
}

/** The one number the owner tapped in Android's contact picker (which grants reading just that one), or null. */
fun readPicked(context: Context, uri: Uri): CallContact? = try {
    context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER, Phone.TYPE, Phone.LABEL), null, null, null)?.use { c ->
        if (!c.moveToFirst()) return null
        val number = CallContact.cleanNumber(c.getString(1).orEmpty()) ?: return null
        val type = Phone.getTypeLabel(context.resources, c.getInt(2), c.getString(3)).toString()
        CallContact(java.util.UUID.randomUUID().toString().take(8), CallContact.cleanName(c.getString(0).orEmpty()),
            CallContact.cleanName(type).lowercase().take(20), number)
    }
} catch (e: RuntimeException) {
    null
}
