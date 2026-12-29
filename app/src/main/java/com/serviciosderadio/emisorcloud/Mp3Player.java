package com.serviciosderadio.emisorcloud;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.util.Log;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Decodifica los fotogramas MP3 que llegan de la nube y los reproduce. */
final class Mp3Player {

    private static final String TAG = "Mp3Player";

    private MediaCodec codec;
    private AudioTrack track;
    private int sampleRate = 48000;
    private int channels = 2;
    private long presentationUs;
    private volatile boolean muted;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    void start() throws IOException {
        try {
            codec = MediaCodec.createDecoderByType("audio/mpeg");
            MediaFormat format = MediaFormat.createAudioFormat("audio/mpeg", 48000, 2);
            codec.configure(format, null, null, 0);
            codec.start();
        } catch (Exception e) {
            throw new IOException("Este teléfono no puede decodificar MP3", e);
        }
        presentationUs = 0;
    }

    void setMuted(boolean value) {
        muted = value;
    }

    void feed(byte[] frame) {
        if (codec == null) return;
        try {
            int index = codec.dequeueInputBuffer(10000);
            if (index >= 0) {
                ByteBuffer buffer = codec.getInputBuffer(index);
                if (buffer != null) {
                    buffer.clear();
                    buffer.put(frame);
                    codec.queueInputBuffer(index, 0, frame.length, presentationUs, 0);
                    presentationUs += 24000;   // 1152 muestras a 48 kHz
                }
            }
            drain();
        } catch (IllegalStateException e) {
            Log.w(TAG, "El decodificador se cerró", e);
        }
    }

    private void drain() {
        while (true) {
            int index = codec.dequeueOutputBuffer(info, 0);
            if (index >= 0) {
                ByteBuffer buffer = codec.getOutputBuffer(index);
                if (buffer != null && info.size > 0 && !muted) {
                    byte[] pcm = new byte[info.size];
                    buffer.position(info.offset);
                    buffer.limit(info.offset + info.size);
                    buffer.get(pcm);
                    AudioTrack out = ensureTrack();
                    if (out != null) {
                        out.write(pcm, 0, pcm.length);
                    }
                }
                codec.releaseOutputBuffer(index, false);
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                MediaFormat format = codec.getOutputFormat();
                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                releaseTrack();
            } else {
                break;
            }
        }
    }

    private AudioTrack ensureTrack() {
        if (track != null && track.getState() == AudioTrack.STATE_INITIALIZED) {
            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                track.play();
            }
            return track;
        }
        int channelMask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = sampleRate;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelMask)
                            .build())
                    .setBufferSizeInBytes(Math.max(min, 16384) * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.play();
        } catch (Exception e) {
            Log.w(TAG, "No se pudo abrir la salida de audio", e);
            track = null;
        }
        return track;
    }

    private void releaseTrack() {
        if (track != null) {
            try {
                track.stop();
            } catch (RuntimeException ignored) {
            }
            track.release();
            track = null;
        }
    }

    void stop() {
        releaseTrack();
        if (codec != null) {
            try {
                codec.stop();
            } catch (Exception ignored) {
            }
            codec.release();
            codec = null;
        }
    }
}
