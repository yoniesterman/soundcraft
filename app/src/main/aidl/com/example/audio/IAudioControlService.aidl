package com.example.audio;

import com.example.audio.ActiveAudioApp;
import com.example.audio.OutputAudioDevice;
import com.example.audio.IAudioPlaybackEventListener;

interface IAudioControlService {
    List<ActiveAudioApp> getActiveAudioApps();
    boolean setAppVolume(String packageName, float volume);
    boolean resetAppVolume(String packageName);
    boolean setMultiSoundEnabled(String packageName, boolean enabled);
    boolean isMultiSoundEnabled(String packageName);
    List<OutputAudioDevice> getAvailableOutputDevices();
    boolean setAppOutputDevice(String packageName, int deviceId, int deviceType, String deviceAddress, String deviceName);
    boolean clearAppOutputDevice(String packageName);
    boolean setDefaultCallBluetoothDevice(int deviceId, int deviceType, String deviceAddress, String deviceName);
    boolean clearDefaultCallBluetoothDevice();
    int getCurrentOutputCategory();
    int getMasterMediaVolume();
    int getMasterMediaMaxVolume();
    void setMasterMediaVolume(int index);
    int getCallVolume();
    int getCallMaxVolume();
    void setCallVolume(int index);
    void registerListener(IAudioPlaybackEventListener listener);
    void unregisterListener(IAudioPlaybackEventListener listener);
    void destroy();
}
