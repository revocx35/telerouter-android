package io.github.revocx35.telerouter.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallContactTest {
    private val dad = CallContact("p1", "Dad", "mobile", "+15550100")

    @Test fun numbersStayOnThePhone() {
        val m = Protocol.phoneContacts(listOf(dad))
        assertEquals("""{"type":"phone_contacts","contacts":[{"id":"p1","name":"Dad","number_type":"mobile"}]}""", m)
        assertFalse(m.contains("5550100"))
    }

    @Test fun aFullListFitsInOneMessage() {
        val full = List(150) { CallContact("abcd%04d".format(it), "N".repeat(60), "t".repeat(20), "+15550100") }
        assertTrue(Protocol.phoneContacts(full).length < 16 * 1024)
    }

    @Test fun onlyPlainPhoneNumbersCanBeDialled() {
        assertEquals("+15550100", CallContact.cleanNumber("+1 (555) 01-00"))
        for (bad in listOf("*21*5550100#", "#31#5550100", "", "12", "5550100,,1", "5550100;ext=1", "abc")) assertNull(bad, CallContact.cleanNumber(bad))
    }

    @Test fun namesAreCleaned() = assertEquals("A b", CallContact.cleanName("  A\n<\"b\\ "))

    @Test fun storedListSurvivesAndABrokenOneIsEmpty() {
        assertEquals(listOf(dad), CallContact.fromJson(CallContact.toJson(listOf(dad))))
        assertEquals(emptyList<CallContact>(), CallContact.fromJson("{oops"))
        assertEquals(emptyList<CallContact>(), CallContact.fromJson("[1,{}]"))
    }

    @Test fun placeCallNeedsBothIds() {
        assertEquals(Protocol.Event.PlaceCall("r1", "p1"), Protocol.parse("""{"type":"place_call","id":"r1","contact":"p1"}"""))
        assertNull(Protocol.parse("""{"type":"place_call","id":"r1","number":"+15550100"}"""))
        assertEquals("""{"type":"call_result","id":"r1","ok":true}""", Protocol.callResult("r1", null))
    }
}
