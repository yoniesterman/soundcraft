package com.example.audio;

import com.example.audio.ActiveAudioApp;

interface IAudioPlaybackEventListener {
    oneway void onPlaybackAppsChanged(in List<ActiveAudioApp> activeApps);
    oneway void onNewPlaybackStarted(String packageName, int uid, int outputCategory);
}
