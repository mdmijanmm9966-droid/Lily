package com.lily.assistant.voice;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

/**
 * VoiceMessageSender for Lili AI (com.lily.assistant).
 * Supports:
 * 1. Recording live spoken voice from mic into an audio file (.m4a / .3gp).
 * 2. Converting spoken/typed text into a voice audio file (.wav) via TextToSpeech (TTS) if desired.
 * 3. Routing playback/audio cleanly between Bluetooth (AirPods) and Phone Speaker.
 * 4. Sending the generated voice clip to a target recipient on WhatsApp, Messenger, or Android Share Sheet.
 */
public class VoiceMessageSender {

    private static final String TAG = "VoiceMessageSender";

    public interface Callback {
        void onStatus(String message);
        void onVoiceReady(File audioFile);
        void onSent(String targetApp, String recipient, File audioFile);
        void onError(String error);
    }

    private final Context context;
    private final AudioManager audioManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MediaRecorder mediaRecorder;
    private File currentAudioFile;
    private boolean isRecording = false;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    public VoiceMessageSender(Context context) {
        this.context = context.getApplicationContext();
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        initTts();
    }

    private void initTts() {
        tts = new TextToSpeech(context, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int langResult = tts.setLanguage(new Locale("bn", "BD"));
                if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.ENGLISH);
                }
                ttsReady = true;
            } else {
                Log.w(TAG, "TTS initialization failed: " + status);
            }
        });
    }

    /**
     * Automatically routes audio to Bluetooth (e.g., AirPods) if connected,
     * otherwise routes to phone speaker.
     */
    public void routeAudioSmart() {
        if (isBluetoothAudioConnected()) {
            routeToBluetooth();
        } else {
            routeToSpeaker();
        }
    }

    public boolean isBluetoothAudioConnected() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) return false;
            int a2dp = adapter.getProfileConnectionState(BluetoothProfile.A2DP);
            int headset = adapter.getProfileConnectionState(BluetoothProfile.HEADSET);
            if (a2dp == BluetoothProfile.STATE_CONNECTED || headset == BluetoothProfile.STATE_CONNECTED) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioManager != null) {
                AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                for (AudioDeviceInfo device : devices) {
                    int type = device.getType();
                    if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                        return true;
                    }
                }
            }
        } catch (SecurityException se) {
            Log.w(TAG, "Bluetooth permission check fallback", se);
        }
        return false;
    }

    public void routeToBluetooth() {
        if (audioManager == null) return;
        audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        audioManager.stopBluetoothSco();
        audioManager.startBluetoothSco();
        audioManager.setBluetoothScoOn(true);
        audioManager.setSpeakerphoneOn(false);
    }

    public void routeToSpeaker() {
        if (audioManager == null) return;
        audioManager.setBluetoothScoOn(false);
        audioManager.stopBluetoothSco();
        audioManager.setMode(AudioManager.MODE_NORMAL);
        audioManager.setSpeakerphoneOn(true);
    }

    /**
     * Starts recording the user's spoken voice into a file inside cache/voice_notes.
     */
    public void startVoiceRecording(Callback callback) {
        if (isRecording) {
            notifyError(callback, "ইতিমধ্যে ভয়েস রেকর্ড চলছে, বস।");
            return;
        }
        try {
            File dir = new File(context.getCacheDir(), "voice_notes");
            if (!dir.exists() && !dir.mkdirs()) {
                notifyError(callback, "ভয়েস ফোল্ডার তৈরি করা যায়নি।");
                return;
            }
            currentAudioFile = new File(dir, "voice_" + UUID.randomUUID().toString().substring(0, 8) + ".m4a");

            mediaRecorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    ? new MediaRecorder(context)
                    : new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mediaRecorder.setAudioSamplingRate(44100);
            mediaRecorder.setAudioEncodingBitRate(128000);
            mediaRecorder.setOutputFile(currentAudioFile.getAbsolutePath());
            mediaRecorder.prepare();
            mediaRecorder.start();
            isRecording = true;
            notifyStatus(callback, "ভয়েস রেকর্ড শুরু হয়েছে, বস... যা বলবেন বলুন।");
        } catch (Exception e) {
            isRecording = false;
            notifyError(callback, "ভয়েস রেকর্ড শুরু করতে সমস্যা হয়েছে: " + e.getMessage());
        }
    }

    /**
     * Stops recording and prepares the audio file to send.
     */
    public File stopVoiceRecording(Callback callback) {
        if (!isRecording || mediaRecorder == null) {
            notifyError(callback, "কোনো সক্রিয় ভয়েস রেকর্ড পাওয়া যায়নি।");
            return null;
        }
        try {
            mediaRecorder.stop();
            mediaRecorder.release();
        } catch (RuntimeException e) {
            Log.w(TAG, "Recorder stop error", e);
        } finally {
            mediaRecorder = null;
            isRecording = false;
        }

        if (currentAudioFile != null && currentAudioFile.exists() && currentAudioFile.length() > 0) {
            notifyStatus(callback, "ভয়েস রেকর্ড সম্পন্ন হয়েছে: " + currentAudioFile.getName());
            if (callback != null) {
                File ready = currentAudioFile;
                mainHandler.post(() -> callback.onVoiceReady(ready));
            }
            return currentAudioFile;
        } else {
            notifyError(callback, "ভয়েস ফাইল খালি বা তৈরি হয়নি।");
            return null;
        }
    }

    /**
     * Synthesizes spoken text into a .wav voice clip file when user wants spoken words
     * converted directly into a voice note file.
     */
    public void synthesizeTextToVoiceFile(String spokenText, Callback callback) {
        if (spokenText == null || spokenText.trim().isEmpty()) {
            notifyError(callback, "ভয়েসে রূপান্তর করার মতো কোনো কথা পাওয়া যায়নি।");
            return;
        }
        if (!ttsReady || tts == null) {
            notifyError(callback, "ভয়েস ইঞ্জিন এখনও প্রস্তুত নয়, একটু পরে চেষ্টা করুন বস।");
            return;
        }
        try {
            File dir = new File(context.getCacheDir(), "voice_notes");
            if (!dir.exists() && !dir.mkdirs()) {
                notifyError(callback, "ভয়েস ফোল্ডার তৈরি করা যায়নি।");
                return;
            }
            File outFile = new File(dir, "tts_voice_" + UUID.randomUUID().toString().substring(0, 8) + ".wav");
            String utteranceId = UUID.randomUUID().toString();

            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String id) {
                    notifyStatus(callback, "কথাগুলো ভয়েস ফাইলে রূপান্তর করা হচ্ছে...");
                }

                @Override
                public void onDone(String id) {
                    if (id.equals(utteranceId)) {
                        currentAudioFile = outFile;
                        if (callback != null) {
                            mainHandler.post(() -> callback.onVoiceReady(outFile));
                        }
                    }
                }

                @Override
                public void onError(String id) {
                    if (id.equals(utteranceId)) {
                        notifyError(callback, "টেক্সট থেকে ভয়েস ফাইল তৈরি করতে ব্যর্থ হয়েছে।");
                    }
                }
            });

            int res = tts.synthesizeToFile(spokenText.trim(), null, outFile, utteranceId);
            if (res != TextToSpeech.SUCCESS) {
                notifyError(callback, "TTS ফাইল সিন্থেসিস শুরু করা যায়নি।");
            }
        } catch (Exception e) {
            notifyError(callback, "ভয়েস ফাইল তৈরিতে ত্রুটি: " + e.getMessage());
        }
    }

    /**
     * Sends the voice file via WhatsApp (with optional phone number in international format without '+', e.g. 8801XXXXXXXXX),
     * Facebook Messenger, or generic Android share sheet.
     */
    public boolean sendVoiceFile(File audioFile, String channel, String recipientPhoneOrName, Callback callback) {
        File targetFile = (audioFile != null && audioFile.exists()) ? audioFile : currentAudioFile;
        if (targetFile == null || !targetFile.exists()) {
            notifyError(callback, "পাঠানোর মতো কোনো ভয়েস ফাইল নেই, বস।");
            return false;
        }

        routeAudioSmart();

        Uri contentUri;
        try {
            String authority = context.getPackageName() + ".fileprovider";
            contentUri = FileProvider.getUriForFile(context, authority, targetFile);
        } catch (Exception e) {
            notifyError(callback, "FileProvider URI তৈরি করা যায়নি: " + e.getMessage());
            return false;
        }

        String normalizedChannel = (channel == null) ? "auto" : channel.trim().toLowerCase(Locale.ROOT);
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("audio/*");
        sendIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
        sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        sendIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        if ("whatsapp".equals(normalizedChannel)) {
            if (recipientPhoneOrName != null && recipientPhoneOrName.matches("\\+?\\d{8,15}")) {
                String cleanNum = recipientPhoneOrName.replaceAll("[^\\d]", "");
                sendIntent.putExtra("jid", cleanNum + "@s.whatsapp.net");
            }
            sendIntent.setPackage("com.whatsapp");
            if (sendIntent.resolveActivity(context.getPackageManager()) == null) {
                sendIntent.setPackage("com.whatsapp.w4b");
            }
        } else if ("messenger".equals(normalizedChannel)) {
            sendIntent.setPackage("com.facebook.orca");
        }

        try {
            if (sendIntent.getPackage() != null && sendIntent.resolveActivity(context.getPackageManager()) != null) {
                context.startActivity(sendIntent);
                notifySent(callback, normalizedChannel, recipientPhoneOrName, targetFile);
                return true;
            } else {
                Intent chooser = Intent.createChooser(sendIntent, "ভয়েস পাঠান");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(chooser);
                notifySent(callback, "share_chooser", recipientPhoneOrName, targetFile);
                return true;
            }
        } catch (Exception e) {
            notifyError(callback, "ভয়েস পাঠাতে গিয়ে সমস্যা হয়েছে: " + e.getMessage());
            return false;
        }
    }

    public boolean isRecording() {
        return isRecording;
    }

    public File getCurrentAudioFile() {
        return currentAudioFile;
    }

    public void release() {
        if (isRecording && mediaRecorder != null) {
            try {
                mediaRecorder.stop();
                mediaRecorder.release();
            } catch (Exception ignored) {
            }
            mediaRecorder = null;
            isRecording = false;
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
    }

    private void notifyStatus(Callback cb, String msg) {
        if (cb != null) mainHandler.post(() -> cb.onStatus(msg));
    }

    private void notifySent(Callback cb, String app, String recipient, File file) {
        if (cb != null) mainHandler.post(() -> cb.onSent(app, recipient, file));
    }

    private void notifyError(Callback cb, String err) {
        if (cb != null) mainHandler.post(() -> cb.onError(err));
    }
}
