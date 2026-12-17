package dev.caraalink.car

import android.service.notification.NotificationListenerService

/**
 * Does nothing itself: Android lets an app read other apps' media sessions (what is playing, and its
 * controls, for the car without Android Auto; see [PhoneMedia]) only while one of its notification
 * listeners is enabled. Notifications are never read.
 */
class MediaAccessService : NotificationListenerService()
