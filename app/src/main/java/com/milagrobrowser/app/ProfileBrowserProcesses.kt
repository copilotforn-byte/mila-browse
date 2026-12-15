package com.milagrobrowser.app

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.ResultReceiver
import android.os.Handler
import android.os.Looper

/** Thin activity wrappers; each is declared in its own process with a unique WebView suffix. */
class PrivateBrowserActivity : BrowserActivity()
class ProfileBrowserSlot00Activity : BrowserActivity()
class ProfileBrowserSlot01Activity : BrowserActivity()
class ProfileBrowserSlot02Activity : BrowserActivity()
class ProfileBrowserSlot03Activity : BrowserActivity()
class ProfileBrowserSlot04Activity : BrowserActivity()
class ProfileBrowserSlot05Activity : BrowserActivity()
class ProfileBrowserSlot06Activity : BrowserActivity()
class ProfileBrowserSlot07Activity : BrowserActivity()
class ProfileBrowserSlot08Activity : BrowserActivity()
class ProfileBrowserSlot09Activity : BrowserActivity()
class ProfileBrowserSlot10Activity : BrowserActivity()
class ProfileBrowserSlot11Activity : BrowserActivity()
class ProfileBrowserSlot12Activity : BrowserActivity()
class ProfileBrowserSlot13Activity : BrowserActivity()
class ProfileBrowserSlot14Activity : BrowserActivity()
class ProfileBrowserSlot15Activity : BrowserActivity()
class ProfileBrowserSlot16Activity : BrowserActivity()
class ProfileBrowserSlot17Activity : BrowserActivity()
class ProfileBrowserSlot18Activity : BrowserActivity()
class ProfileBrowserSlot19Activity : BrowserActivity()
class ProfileBrowserSlot20Activity : BrowserActivity()

class SiteDataSlot00Activity : SiteDataActivity()
class SiteDataSlot01Activity : SiteDataActivity()
class SiteDataSlot02Activity : SiteDataActivity()
class SiteDataSlot03Activity : SiteDataActivity()
class SiteDataSlot04Activity : SiteDataActivity()
class SiteDataSlot05Activity : SiteDataActivity()
class SiteDataSlot06Activity : SiteDataActivity()
class SiteDataSlot07Activity : SiteDataActivity()
class SiteDataSlot08Activity : SiteDataActivity()
class SiteDataSlot09Activity : SiteDataActivity()
class SiteDataSlot10Activity : SiteDataActivity()
class SiteDataSlot11Activity : SiteDataActivity()
class SiteDataSlot12Activity : SiteDataActivity()
class SiteDataSlot13Activity : SiteDataActivity()
class SiteDataSlot14Activity : SiteDataActivity()
class SiteDataSlot15Activity : SiteDataActivity()
class SiteDataSlot16Activity : SiteDataActivity()
class SiteDataSlot17Activity : SiteDataActivity()
class SiteDataSlot18Activity : SiteDataActivity()
class SiteDataSlot19Activity : SiteDataActivity()
class SiteDataSlot20Activity : SiteDataActivity()

/** Storage maintenance runs inside the selected profile's own process and cookie jar. */
open class ProfileStorageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val profileId = intent?.getStringExtra(MilaApplication.EXTRA_STORAGE_PROFILE_ID).orEmpty()
        val receiver = if (android.os.Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra(MilaApplication.EXTRA_STORAGE_RESULT, ResultReceiver::class.java)
        else intent?.getParcelableExtra<ResultReceiver>(MilaApplication.EXTRA_STORAGE_RESULT)
        val app = application as MilaApplication
        val declaredSlot = ProfileProcessSlots.slotFromServiceClassName(javaClass.name)
        app.afterWebViewStartup {
            Handler(Looper.getMainLooper()).post {
                if (profileId.isBlank() || declaredSlot == null || ProfileProcessSlots.currentProcessSlot() != declaredSlot) {
                    receiver?.send(0, Bundle())
                    stopSelf(startId)
                } else {
                    if (intent?.getBooleanExtra(MilaApplication.EXTRA_CLEAR_CACHE_ONLY, false) == true) {
                        app.clearCurrentProcessProfileCache(profileId, declaredSlot) { success ->
                            receiver?.send(if (success) MilaApplication.RESULT_CACHE_CLEARED else 0, Bundle())
                            stopSelf(startId)
                        }
                    } else {
                        app.clearCurrentProcessProfileData(profileId, declaredSlot) { success ->
                            receiver?.send(if (success) MilaApplication.RESULT_STORAGE_CLEARED else 0, Bundle())
                            stopSelf(startId)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }
}

class ProfileStorageSlot00Service : ProfileStorageService()
class ProfileStorageSlot01Service : ProfileStorageService()
class ProfileStorageSlot02Service : ProfileStorageService()
class ProfileStorageSlot03Service : ProfileStorageService()
class ProfileStorageSlot04Service : ProfileStorageService()
class ProfileStorageSlot05Service : ProfileStorageService()
class ProfileStorageSlot06Service : ProfileStorageService()
class ProfileStorageSlot07Service : ProfileStorageService()
class ProfileStorageSlot08Service : ProfileStorageService()
class ProfileStorageSlot09Service : ProfileStorageService()
class ProfileStorageSlot10Service : ProfileStorageService()
class ProfileStorageSlot11Service : ProfileStorageService()
class ProfileStorageSlot12Service : ProfileStorageService()
class ProfileStorageSlot13Service : ProfileStorageService()
class ProfileStorageSlot14Service : ProfileStorageService()
class ProfileStorageSlot15Service : ProfileStorageService()
class ProfileStorageSlot16Service : ProfileStorageService()
class ProfileStorageSlot17Service : ProfileStorageService()
class ProfileStorageSlot18Service : ProfileStorageService()
class ProfileStorageSlot19Service : ProfileStorageService()
class ProfileStorageSlot20Service : ProfileStorageService()
