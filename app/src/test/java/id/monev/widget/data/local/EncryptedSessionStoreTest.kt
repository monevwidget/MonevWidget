package id.monev.widget.data.local

import android.content.SharedPreferences
import java.io.IOException
import java.lang.reflect.Proxy
import java.security.GeneralSecurityException
import java.security.ProviderException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class EncryptedSessionStoreTest {

    @Test
    fun `returns prefs immediately when first open succeeds`() {
        val expected = dummyPrefs()
        var openCalls = 0
        var deletePrefsCalls = 0
        var deleteAliasCalls = 0

        val result = EncryptedSessionStore.createEncryptedPrefsWithRecovery(
            openPrefs = {
                openCalls++
                expected
            },
            deletePrefsFile = { deletePrefsCalls++ },
            deleteMasterKeyAlias = { deleteAliasCalls++ },
        )

        assertSame(expected, result)
        assertEquals(1, openCalls)
        assertEquals(0, deletePrefsCalls)
        assertEquals(0, deleteAliasCalls)
    }

    @Test
    fun `deletes prefs only when second open succeeds after prefs corruption`() {
        val expected = dummyPrefs()
        val events = mutableListOf<String>()
        var attempts = 0

        val result = EncryptedSessionStore.createEncryptedPrefsWithRecovery(
            openPrefs = {
                attempts++
                events += "open-$attempts"
                if (attempts == 1) {
                    throw GeneralSecurityException("corrupt keyset")
                }
                expected
            },
            deletePrefsFile = { events += "delete-prefs" },
            deleteMasterKeyAlias = { events += "delete-alias" },
        )

        assertSame(expected, result)
        assertEquals(listOf("open-1", "delete-prefs", "open-2"), events)
    }

    @Test
    fun `deletes master key alias and retries when second open fails due to corrupt keystore`() {
        val expected = dummyPrefs()
        val events = mutableListOf<String>()
        var attempts = 0

        val result = EncryptedSessionStore.createEncryptedPrefsWithRecovery(
            openPrefs = {
                attempts++
                events += "open-$attempts"
                when (attempts) {
                    1 -> throw IOException("wrapped keystore failure", ProviderException("bad keystore"))
                    2 -> throw GeneralSecurityException("corrupted master key alias")
                    else -> expected
                }
            },
            deletePrefsFile = { events += "delete-prefs" },
            deleteMasterKeyAlias = { events += "delete-alias" },
        )

        assertSame(expected, result)
        assertEquals(
            listOf("open-1", "delete-prefs", "open-2", "delete-alias", "delete-prefs", "open-3"),
            events,
        )
    }

    @Test
    fun `propagates non-recoverable runtime error without deleting keystore or prefs`() {
        var deletePrefsCalls = 0
        var deleteAliasCalls = 0

        try {
            EncryptedSessionStore.createEncryptedPrefsWithRecovery(
                openPrefs = { throw IllegalStateException("unexpected bug") },
                deletePrefsFile = { deletePrefsCalls++ },
                deleteMasterKeyAlias = { deleteAliasCalls++ },
            )
            fail("Expected IllegalStateException to propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("unexpected bug", expected.message)
        }

        assertEquals(0, deletePrefsCalls)
        assertEquals(0, deleteAliasCalls)
    }

    private fun dummyPrefs(): SharedPreferences = Proxy.newProxyInstance(
        SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java),
    ) { _, _, _ -> null } as SharedPreferences
}
