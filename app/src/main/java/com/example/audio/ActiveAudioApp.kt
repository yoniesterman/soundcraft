package com.example.audio

import android.os.Parcel
import android.os.Parcelable

data class ActiveAudioApp(
    val packageName: String,
    val uid: Int,
    val pid: Int,
    val playerId: Int,
    val playerState: Int,
    val volumeMultiplier: Float,
    val supportsVolumeControl: Boolean,
    val multiSoundEnabled: Boolean,
    val routedDeviceId: Int,
    val routedDeviceName: String
) : Parcelable {
    constructor(parcel: Parcel) : this(
        packageName = parcel.readString() ?: "",
        uid = parcel.readInt(),
        pid = parcel.readInt(),
        playerId = parcel.readInt(),
        playerState = parcel.readInt(),
        volumeMultiplier = parcel.readFloat(),
        supportsVolumeControl = parcel.readInt() == 1,
        multiSoundEnabled = parcel.readInt() == 1,
        routedDeviceId = parcel.readInt(),
        routedDeviceName = parcel.readString() ?: ""
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeString(packageName)
        parcel.writeInt(uid)
        parcel.writeInt(pid)
        parcel.writeInt(playerId)
        parcel.writeInt(playerState)
        parcel.writeFloat(volumeMultiplier)
        parcel.writeInt(if (supportsVolumeControl) 1 else 0)
        parcel.writeInt(if (multiSoundEnabled) 1 else 0)
        parcel.writeInt(routedDeviceId)
        parcel.writeString(routedDeviceName)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<ActiveAudioApp> {
        override fun createFromParcel(parcel: Parcel): ActiveAudioApp = ActiveAudioApp(parcel)
        override fun newArray(size: Int): Array<ActiveAudioApp?> = arrayOfNulls(size)
    }
}
