package com.airtransfer.app

import android.app.Application

class AirTransferApp : Application() {
    val nearby by lazy { com.airtransfer.app.v3.NearbySession(this, kotlinx.coroutines.MainScope()) }
}
