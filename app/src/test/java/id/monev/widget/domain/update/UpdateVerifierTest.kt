package id.monev.widget.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateVerifierTest {
    private val installed = InstalledApp(
        packageName = "id.monev.widget",
        versionName = "1.0.3",
        versionCode = 4,
        signerSha256 = setOf("OLD:KEY", "AA:BB"),
    )

    private fun facts(
        pkg: String = "id.monev.widget",
        code: Long = 5,
        signers: Set<String> = setOf("AA:BB"),
    ) = ApkFacts(pkg, code, signers)

    @Test
    fun `a newer build of this app signed by the same key passes`() {
        assertNull(UpdateVerifier.problem(facts(), installed))
    }

    @Test
    fun `a key from the installed app's history is accepted`() {
        assertNull(UpdateVerifier.problem(facts(signers = setOf("OLD:KEY")), installed))
    }

    @Test
    fun `a file the system could not read is corrupt`() {
        assertEquals(UpdateFailure.CORRUPT, UpdateVerifier.problem(null, installed))
    }

    @Test
    fun `another package is refused`() {
        assertEquals(UpdateFailure.WRONG_APP, UpdateVerifier.problem(facts(pkg = "com.example.fake"), installed))
    }

    @Test
    fun `the same or an older build is refused`() {
        assertEquals(UpdateFailure.NOT_NEWER, UpdateVerifier.problem(facts(code = 4), installed))
        assertEquals(UpdateFailure.NOT_NEWER, UpdateVerifier.problem(facts(code = 3), installed))
    }

    @Test
    fun `a different signer or none at all is refused`() {
        assertEquals(UpdateFailure.WRONG_SIGNER, UpdateVerifier.problem(facts(signers = setOf("EVIL:KEY")), installed))
        assertEquals(UpdateFailure.WRONG_SIGNER, UpdateVerifier.problem(facts(signers = emptySet()), installed))
    }
}
