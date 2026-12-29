package com.serviciosderadio.emisorcloud;

import de.sciss.jump3r.mp3.BitStream;
import de.sciss.jump3r.mp3.GainAnalysis;
import de.sciss.jump3r.mp3.ID3Tag;
import de.sciss.jump3r.mp3.Lame;
import de.sciss.jump3r.mp3.LameGlobalFlags;
import de.sciss.jump3r.mp3.MPEGMode;
import de.sciss.jump3r.mp3.Presets;
import de.sciss.jump3r.mp3.Quantize;
import de.sciss.jump3r.mp3.QuantizePVT;
import de.sciss.jump3r.mp3.Reservoir;
import de.sciss.jump3r.mp3.Takehiro;
import de.sciss.jump3r.mp3.VBRTag;
import de.sciss.jump3r.mp3.VbrMode;
import de.sciss.jump3r.mp3.Version;
import de.sciss.jump3r.mpg.Common;
import de.sciss.jump3r.mpg.Interface;
import de.sciss.jump3r.mpg.MPGLib;

/**
 * Codificador MP3 del emisor: 48 kHz, estéreo, 128 kbps CBR, sin depósito de
 * bits, el mismo perfil que el emisor de Windows para que el servidor no tenga
 * que recodificar nada.
 *
 * Es LAME en Java (jump3r, de Ken Händel, licencia LGPL) montado a mano para no
 * depender de javax.sound, que no existe en Android.
 */
final class Mp3Encoder {

    private Lame lame;
    private LameGlobalFlags gfp;
    private int channels = 2;

    /** Abre el codificador. Devuelve false y deja `error` si LAME no lo acepta. */
    boolean open(int sampleRate, int channelCount, int kbps, int quality, StringBuilder error) {
        close();
        channels = channelCount;
        GainAnalysis ga = new GainAnalysis();
        BitStream bs = new BitStream();
        Presets p = new Presets();
        QuantizePVT qupvt = new QuantizePVT();
        Quantize qu = new Quantize();
        VBRTag vbr = new VBRTag();
        Version ver = new Version();
        ID3Tag id3 = new ID3Tag();
        Reservoir rv = new Reservoir();
        Takehiro tak = new Takehiro();
        MPGLib mpg = new MPGLib();
        Interface intf = new Interface();
        Common common = new Common();

        lame = new Lame();
        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg);
        bs.setModules(ga, mpg, ver, vbr);
        id3.setModules(bs, ver);
        p.setModules(lame);
        qu.setModules(bs, rv, qupvt, tak);
        qupvt.setModules(tak, rv, lame.enc.psy);
        rv.setModules(bs);
        tak.setModules(qupvt);
        vbr.setModules(lame, bs, ver);
        mpg.setModules(intf, common);
        intf.setModules(vbr, common);

        gfp = lame.lame_init();
        if (gfp == null) {
            error.append("No se pudo abrir el codificador MP3");
            return false;
        }
        gfp.num_channels = channelCount;
        gfp.in_samplerate = sampleRate;
        gfp.out_samplerate = sampleRate;
        gfp.mode = channelCount == 1 ? MPEGMode.MONO : MPEGMode.JOINT_STEREO;
        gfp.brate = kbps;
        gfp.quality = quality;
        gfp.VBR = VbrMode.vbr_off;
        gfp.write_id3tag_automatic = false;
        gfp.findReplayGain = false;
        gfp.disable_reservoir = true;
        int rc = lame.lame_init_params(gfp);
        if (rc < 0) {
            error.append("El codificador MP3 rechazó la configuración (").append(rc).append(')');
            close();
            return false;
        }
        return true;
    }

    /** Codifica `frames` muestras por canal de PCM entrelazado de 16 bits. */
    int encode(short[] pcm, int frames, byte[] mp3) {
        if (lame == null || frames <= 0) return 0;
        int[] left = new int[frames];
        int[] right;
        if (channels == 1) {
            for (int i = 0; i < frames; i++) left[i] = pcm[i];
            right = left;
        } else {
            right = new int[frames];
            for (int i = 0; i < frames; i++) {
                left[i] = pcm[2 * i];
                right[i] = pcm[2 * i + 1];
            }
        }
        return lame.lame_encode_buffer_int(gfp, left, right, frames, mp3, 0, mp3.length);
    }

    int flush(byte[] mp3) {
        if (lame == null) return 0;
        return lame.lame_encode_flush(gfp, mp3, 0, mp3.length);
    }

    void close() {
        if (lame != null && gfp != null) {
            try {
                lame.lame_close(gfp);
            } catch (RuntimeException ignored) {
            }
        }
        lame = null;
        gfp = null;
    }
}
