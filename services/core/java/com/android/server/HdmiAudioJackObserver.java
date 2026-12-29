/*
 * Copyright (C) 2026 The LineageOS for PCs Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server;

import android.media.AudioManager;
import android.os.Process;
import android.util.Slog;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The sound of a display on HDMI or DisplayPort, on a PC (#250).
 *
 * <p>A PC's sound card has an "HDMI/DP,pcm=N Jack" control for each display output (Intel and SOF
 * on the sound card, AMD and NVIDIA on a card of the GPU), on while a display that takes sound is
 * connected. The kernel has no switch or extcon for them, so nothing told AudioService. This
 * connects {@link AudioManager#DEVICE_OUT_HDMI} while a jack is on, with that jack's PCM as its
 * address ("CARD_n_DEV_m", which the audio HAL opens) and the display's name from its ELD.
 *
 * <p>Every display with sound is an output of its own, so each monitor can be picked by name in the
 * output switcher and the sound panel. Android plays media on the wired output connected last, so
 * the display plugged in last plays unless the person picks another one, and when it goes the one
 * connected before it takes over.
 */
final class HdmiAudioJackObserver implements Runnable {
    private static final String TAG = "HdmiAudioJackObserver";

    // A mode change (a new resolution or refresh rate) turns the jack off and on again: a change
    // counts once it has held this long, or media playing on the display would stop at each one.
    private static final int SETTLE_MS = 1500;

    private final AudioManager mAudioManager;
    // The displays connected to AudioService, by address, with the name they were connected with.
    private final Map<String, String> mConnected = new LinkedHashMap<>();

    /**
     * Waits until the jacks that are on differ from {@code jacks}, or until {@code timeoutMs} has
     * passed (never when negative), and returns them: one line per jack,
     * "CARD_n_DEV_m\tdisplay name\n".
     */
    private static native String nativeWaitForChange(String jacks, int timeoutMs);

    private HdmiAudioJackObserver(AudioManager audioManager) {
        mAudioManager = audioManager;
    }

    static void start(AudioManager audioManager) {
        new Thread(new HdmiAudioJackObserver(audioManager), TAG).start();
    }

    @Override
    public void run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        String jacks = "";
        while (true) {
            jacks = nativeWaitForChange(jacks, -1);
            String settled;
            do {
                settled = jacks;
                jacks = nativeWaitForChange(settled, SETTLE_MS);
            } while (!jacks.equals(settled));
            update(parse(jacks));
        }
    }

    private static Map<String, String> parse(String jacks) {
        Map<String, String> names = new LinkedHashMap<>();
        for (String line : jacks.split("\n")) {
            String[] jack = line.split("\t", 2);
            if (jack.length == 2) {
                names.put(jack[0], jack[1]);
            }
        }
        return names;
    }

    private void update(Map<String, String> jacks) {
        // A display that went away, or another monitor on the same output (a new name), goes first.
        Iterator<Map.Entry<String, String>> connected = mConnected.entrySet().iterator();
        while (connected.hasNext()) {
            Map.Entry<String, String> display = connected.next();
            if (!display.getValue().equals(jacks.get(display.getKey()))) {
                setConnectionState(0, display.getKey(), display.getValue());
                connected.remove();
            }
        }
        List<String> newJacks = new ArrayList<>(jacks.keySet());
        newJacks.removeAll(mConnected.keySet());
        // Of the jacks that came on together (at boot), the first card's first one is connected last,
        // so it is the one that plays, as when only one display was connected at a time.
        for (int i = newJacks.size() - 1; i >= 0; i--) {
            String address = newJacks.get(i);
            String name = jacks.get(address);
            mConnected.put(address, name);
            setConnectionState(1, address, name);
        }
    }

    private void setConnectionState(int state, String address, String name) {
        Slog.i(TAG, (state == 1 ? "connected " : "disconnected ") + name + " on " + address);
        mAudioManager.setWiredDeviceConnectionState(AudioManager.DEVICE_OUT_HDMI, state, address,
                name);
    }
}
