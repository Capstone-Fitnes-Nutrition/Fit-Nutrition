package sheridan.dheripu.fitnutrition.model.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectOutcomesTest {

    @Test
    fun nothingGrantedIsAccessDenied() {
        assertEquals(
            ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED),
            ConnectOutcomes.afterPermission(grantedCount = 0)
        )
        assertNull(ConnectOutcomes.afterPermission(grantedCount = 3))
    }

    @Test
    fun syncWithSourcesConnects() {
        assertEquals(
            ConnectOutcome.Connected,
            ConnectOutcomes.afterSync(readFailed = false, sourceCount = 1)
        )
    }

    @Test
    fun emptyDayIsNoWatchData() {
        assertEquals(
            ConnectOutcome.Failed(ConnectFailure.NO_WATCH_DATA),
            ConnectOutcomes.afterSync(readFailed = false, sourceCount = 0)
        )
    }

    @Test
    fun readErrorWinsOverEmptyDay() {
        assertEquals(
            ConnectOutcome.Failed(ConnectFailure.READ_FAILED),
            ConnectOutcomes.afterSync(readFailed = true, sourceCount = 0)
        )
    }

    @Test
    fun missingAccessIsReportedBeforeAnEmptyDay() {
        assertEquals(
            ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED),
            ConnectOutcomes.afterSync(readFailed = false, sourceCount = 0, hasAccess = false)
        )
    }

    @Test
    fun demoHasOneSuccessAndEveryFailure() {
        val outcomes = DemoScenario.entries.map { it.outcome }
        assertEquals(1, outcomes.count { it == ConnectOutcome.Connected })
        assertEquals(
            ConnectFailure.entries.toSet(),
            outcomes.filterIsInstance<ConnectOutcome.Failed>().map { it.reason }.toSet()
        )
    }
}
