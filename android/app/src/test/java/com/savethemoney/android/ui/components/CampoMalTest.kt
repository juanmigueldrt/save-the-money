package com.savethemoney.android.ui.components

import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lo que TalkBack lee en un campo que no vale. */
class CampoMalTest {
    @Test
    fun elErrorVaEnElCampo() {
        val lee = SemanticsConfiguration().apply { campoMal("Ponle un nombre.") }
        assertEquals("Ponle un nombre.", lee.getOrNull(SemanticsProperties.Error))
    }

    @Test
    fun elQueValeNoDiceNada() {
        assertNull(SemanticsConfiguration().apply { campoMal(null) }.getOrNull(SemanticsProperties.Error))
    }
}
