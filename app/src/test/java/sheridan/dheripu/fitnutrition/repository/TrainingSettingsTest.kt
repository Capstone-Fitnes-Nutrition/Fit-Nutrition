package sheridan.dheripu.fitnutrition.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.data.TrainingSettingsViewModel

class TrainingSettingsTest {
    @Test
    fun strictSplitStartsOn() {
        assertTrue(InMemoryTrainingSettings().strictSplit.value)
        assertTrue(TrainingSettingsViewModel(InMemoryTrainingSettings()).strictSplit.value)
    }

    @Test
    fun theSwitchTurnsTheRulesOffAndOnAgain() {
        val store = InMemoryTrainingSettings()
        val viewModel = TrainingSettingsViewModel(store)
        viewModel.setStrictSplit(false)
        assertFalse(store.strictSplit.value)
        viewModel.setStrictSplit(true)
        assertTrue(viewModel.strictSplit.value)
    }
}
