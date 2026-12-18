package com.example.audio

import android.os.Parcel
import android.os.Parcelable

data class OutputAudioDevice(
    val id: Int,
    val type: Int,
    val productName: String,
    val address: String,
    val category: Int
) : Parcelable {
    constructor(parcel: Parcel) : this(
        id = parcel.readInt(),
        type = parcel.readInt(),
        productName = parcel.readString() ?: "",
        address = parcel.readString() ?: "",
        category = parcel.readInt()
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeInt(id)
        parcel.writeInt(type)
        parcel.writeString(productName)
        parcel.writeString(address)
        parcel.writeInt(category)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<OutputAudioDevice> {
        const val CATEGORY_SPEAKER = 0
        const val CATEGORY_BLUETOOTH = 1
        const val CATEGORY_WIRED_USB = 2

        override fun createFromParcel(parcel: Parcel): OutputAudioDevice = OutputAudioDevice(parcel)
        override fun newArray(size: Int): Array<OutputAudioDevice?> = arrayOfNulls(size)
    }
}
