package tv.myliststv.launcher

import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.myliststv.launcher.data.RecJobs
import tv.myliststv.launcher.services.RecReceiver
import tv.myliststv.launcher.services.RecService

/** The alarm that fetches the account's recording jobs hands the work to the recording service: a receiver has only seconds, the network may need more. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = App::class)
class RecReceiverTest {
    @Test fun fetchingJobsIsHandedToTheService() {
        val app = App.instance
        RecReceiver().onReceive(app, Intent(RecJobs.ACTION_JOBS))
        val started = shadowOf(app).nextStartedService
        assertNotNull(started); assertEquals(RecService::class.java.name, started.component!!.className); assertEquals(RecJobs.ACTION_JOBS, started.action)
    }
}
