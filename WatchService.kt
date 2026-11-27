package mod.club

import android.app.*
import android.content.Intent

class WatchService : Service() {
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("w", "Слежение", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "w")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Пернатый модер работает").build())
        Tg.start(this)
        return START_STICKY
    }
}
