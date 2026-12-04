package app.orbit.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupChecksTest {
    @Test
    fun findsThePackageInAComponentList() {
        val list = "com.other/com.other.Service:app.orbit.android/app.orbit.android.Listener"
        assertTrue(listNamesPackage(list, "app.orbit.android"))
    }

    @Test
    fun doesNotMatchAPackageWithTheSamePrefix() {
        assertFalse(listNamesPackage("app.orbit.android.other/Service", "app.orbit.android"))
    }

    @Test
    fun treatsMissingOrEmptyListsAsNotEnabled() {
        assertFalse(listNamesPackage(null, "app.orbit.android"))
        assertFalse(listNamesPackage("", "app.orbit.android"))
    }
}
