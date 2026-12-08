package app.ajimi.ui.screens

import app.ajimi.data.local.MemberEntity
import app.ajimi.domain.journal.UuidV7
import app.ajimi.domain.notebook.NotebookStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsStateTest {

    @Test
    fun `nothing to show before the notebook exists`() {
        val state = settingsState(NotebookStatus.NotConfigured, emptyList())
        assertFalse(state.notebookConfigured)
        assertNull(state.invitationLink)
    }

    @Test
    fun `separates this phone's member from the other one`() {
        val notebook = UuidV7.generate()
        val state = settingsState(
            NotebookStatus.Configured(notebook, "me"),
            listOf(MemberEntity("other", "Sarah"), MemberEntity("me", "Mehdi")),
        )
        assertTrue(state.notebookConfigured)
        assertEquals("Mehdi", state.myName)
        assertEquals(listOf("Sarah"), state.otherMembers)
        assertEquals("ajimi://join?notebook=$notebook", state.invitationLink)
    }
}
