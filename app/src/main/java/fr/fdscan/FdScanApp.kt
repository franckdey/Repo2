package fr.fdscan

import android.app.Application
import fr.fdscan.data.RecentRepository
import fr.fdscan.work.PurgeWorker
import org.opencv.android.OpenCVLoader

class FdScanApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OpenCVLoader.initLocal()
        PurgeWorker.schedule(this)
        Thread { RecentRepository(this).purge() }.start()
    }
}
