package dev.caraalink.settings

import android.annotation.SuppressLint
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import dev.caraalink.R
import dev.caraalink.service.CompanionConnectService

/**
 * One-shot screen that associates the car with CompanionDeviceManager so AA Bridge may auto-connect
 * when its Bluetooth appears. Android 13+ only (the Executor callback and the association info it
 * returns). The user picks the car from the system dialog; we then observe its presence.
 */
class CompanionSetupActivity : ComponentActivity() {

    private val cdm by lazy { getSystemService(CompanionDeviceManager::class.java) }

    private val chooser = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        // The association itself arrives in the callback below; a cancel here just closes the screen.
        if (it.resultCode != RESULT_OK) finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            toast(getString(R.string.autoconnect_need_13)); finish(); return
        }
        toast(getString(R.string.autoconnect_pick))
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().build())
            .setSingleDevice(false)
            .build()
        cdm.associate(request, mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                chooser.launch(IntentSenderRequest.Builder(intentSender).build())
            }

            override fun onAssociationCreated(associationInfo: AssociationInfo) = onAssociated(associationInfo)

            override fun onFailure(error: CharSequence?) {
                toast(getString(R.string.autoconnect_failed, error ?: "")); finish()
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun onAssociated(info: AssociationInfo) {
        val name = info.displayName?.toString() ?: dev.caraalink.settings.AppSettings.carName(this)
        AppSettings.setAutoConnect(this, true)
        AppSettings.setAutoConnectName(this, name)
        // Ask the system to call CompanionConnectService when this car is near.
        runCatching { info.deviceMacAddress?.let { cdm.startObservingDevicePresence(it.toString().uppercase()) } }
            .onFailure { Log.w(TAG, "startObservingDevicePresence failed", it) }
        // Touch the service class so it is linked even if the system binds it lazily.
        CompanionConnectService::class.java
        toast(getString(R.string.autoconnect_set, name))
        finish()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val TAG = "CompanionSetup"
    }
}

/** Turns auto-connect off: forget the association and stop watching for the car. Best-effort. */
@android.annotation.SuppressLint("MissingPermission")
fun disableAutoConnect(context: android.content.Context) {
    AppSettings.setAutoConnect(context, false)
    AppSettings.setAutoConnectName(context, null)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return
    runCatching {
        cdm.myAssociations.forEach { info ->
            info.deviceMacAddress?.let { runCatching { cdm.stopObservingDevicePresence(it.toString().uppercase()) } }
            cdm.disassociate(info.id)
        }
    }
}
