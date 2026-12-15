package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SharedPreferencesSavedConnectionStorageTest {
    @Test
    fun persists_and_clears_the_catalog_string_across_instances() {
        val context = RuntimeEnvironment.getApplication()
        val storage = SharedPreferencesSavedConnectionStorage(context)
        storage.clear()
        assertNull(storage.read())

        storage.write("catalog-value")

        val recreated = SharedPreferencesSavedConnectionStorage(context)
        org.junit.Assert.assertEquals("catalog-value", recreated.read())
        recreated.clear()
        assertNull(SharedPreferencesSavedConnectionStorage(context).read())
    }
}
