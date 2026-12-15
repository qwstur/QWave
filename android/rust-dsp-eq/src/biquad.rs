use std::f64::consts::PI;

/// Center frequencies for the 5-band parametric equalizer (Hz).
pub const BAND_FREQUENCIES_HZ: [f64; 5] = [60.0, 230.0, 910.0, 3600.0, 14000.0];
pub const BASS_BOOST_FREQ_HZ: f64 = 80.0;

#[derive(Clone, Copy, Debug)]
struct BiquadCoeffs {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
}

impl Default for BiquadCoeffs {
    fn default() -> Self {
        Self {
            b0: 1.0,
            b1: 0.0,
            b2: 0.0,
            a1: 0.0,
            a2: 0.0,
        }
    }
}

#[derive(Clone, Copy, Debug, Default)]
struct BiquadChannelState {
    z1: f64,
    z2: f64,
}

#[derive(Clone, Debug)]
struct BiquadFilter {
    coeffs: BiquadCoeffs,
    states: Vec<BiquadChannelState>,
}

impl BiquadFilter {
    fn new(channels: usize) -> Self {
        Self {
            coeffs: BiquadCoeffs::default(),
            states: vec![BiquadChannelState::default(); channels.max(1)],
        }
    }

    fn reset(&mut self, channels: usize) {
        self.states = vec![BiquadChannelState::default(); channels.max(1)];
    }

    /// Transposed Direct Form II sample processing for minimal numerical noise.
    #[inline]
    fn process_sample(&mut self, ch: usize, input: f64) -> f64 {
        let st = &mut self.states[ch];
        let c = self.coeffs;
        let out = c.b0 * input + st.z1;
        st.z1 = c.b1 * input - c.a1 * out + st.z2;
        st.z2 = c.b2 * input - c.a2 * out;
        out
    }

    fn set_peaking(&mut self, sample_rate: f64, freq: f64, q: f64, gain_db: f64) {
        if gain_db.abs() < 0.01 || freq >= sample_rate * 0.48 {
            self.coeffs = BiquadCoeffs::default();
            return;
        }
        let a = 10.0_f64.powf(gain_db / 40.0);
        let w0 = 2.0 * PI * freq / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q);

        let b0 = 1.0 + alpha * a;
        let b1 = -2.0 * cos_w0;
        let b2 = 1.0 - alpha * a;
        let a0 = 1.0 + alpha / a;
        let a1 = -2.0 * cos_w0;
        let a2 = 1.0 - alpha / a;

        self.coeffs = BiquadCoeffs {
            b0: b0 / a0,
            b1: b1 / a0,
            b2: b2 / a0,
            a1: a1 / a0,
            a2: a2 / a0,
        };
    }

    fn set_low_shelf(&mut self, sample_rate: f64, freq: f64, gain_db: f64) {
        if gain_db.abs() < 0.01 || freq >= sample_rate * 0.48 {
            self.coeffs = BiquadCoeffs::default();
            return;
        }
        let a = 10.0_f64.powf(gain_db / 40.0);
        let w0 = 2.0 * PI * freq / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / 2.0 * ((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0).max(0.01).sqrt();
        let two_sqrt_a_alpha = 2.0 * a.sqrt() * alpha;

        let b0 = a * ((a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha);
        let b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cos_w0);
        let b2 = a * ((a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha);
        let a0 = (a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha;
        let a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cos_w0);
        let a2 = (a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha;

        self.coeffs = BiquadCoeffs {
            b0: b0 / a0,
            b1: b1 / a0,
            b2: b2 / a0,
            a1: a1 / a0,
            a2: a2 / a0,
        };
    }

    fn set_high_shelf(&mut self, sample_rate: f64, freq: f64, gain_db: f64) {
        if gain_db.abs() < 0.01 || freq >= sample_rate * 0.48 {
            self.coeffs = BiquadCoeffs::default();
            return;
        }
        let a = 10.0_f64.powf(gain_db / 40.0);
        let w0 = 2.0 * PI * freq / sample_rate;
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / 2.0 * ((a + 1.0 / a) * (1.0 / 0.85 - 1.0) + 2.0).max(0.01).sqrt();
        let two_sqrt_a_alpha = 2.0 * a.sqrt() * alpha;

        let b0 = a * ((a + 1.0) + (a - 1.0) * cos_w0 + two_sqrt_a_alpha);
        let b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cos_w0);
        let b2 = a * ((a + 1.0) + (a - 1.0) * cos_w0 - two_sqrt_a_alpha);
        let a0 = (a + 1.0) - (a - 1.0) * cos_w0 + two_sqrt_a_alpha;
        let a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cos_w0);
        let a2 = (a + 1.0) - (a - 1.0) * cos_w0 - two_sqrt_a_alpha;

        self.coeffs = BiquadCoeffs {
            b0: b0 / a0,
            b1: b1 / a0,
            b2: b2 / a0,
            a1: a1 / a0,
            a2: a2 / a0,
        };
    }
}

pub struct EqualizerPipeline {
    sample_rate: f64,
    channels: usize,
    enabled: bool,
    gains_db: [f64; 5],
    bass_boost_strength: f64,
    bands: [BiquadFilter; 5],
    bass_filter: BiquadFilter,
}

impl EqualizerPipeline {
    pub fn new(sample_rate: u32, channels: usize) -> Self {
        let ch = channels.clamp(1, 8);
        let mut eq = Self {
            sample_rate: (sample_rate.max(8000)) as f64,
            channels: ch,
            enabled: false,
            gains_db: [0.0; 5],
            bass_boost_strength: 0.0,
            bands: [
                BiquadFilter::new(ch),
                BiquadFilter::new(ch),
                BiquadFilter::new(ch),
                BiquadFilter::new(ch),
                BiquadFilter::new(ch),
            ],
            bass_filter: BiquadFilter::new(ch),
        };
        eq.recompute_coefficients();
        eq
    }

    pub fn configure(&mut self, sample_rate: u32, channels: usize) {
        self.sample_rate = (sample_rate.max(8000)) as f64;
        self.channels = channels.clamp(1, 8);
        for band in &mut self.bands {
            band.reset(self.channels);
        }
        self.bass_filter.reset(self.channels);
        self.recompute_coefficients();
    }

    pub fn update_params(&mut self, enabled: bool, gains_db: [f64; 5], bass_boost: f64) {
        self.enabled = enabled;
        for i in 0..5 {
            self.gains_db[i] = gains_db[i].clamp(-12.0, 12.0);
        }
        self.bass_boost_strength = bass_boost.clamp(0.0, 1.0);
        self.recompute_coefficients();
    }

    fn recompute_coefficients(&mut self) {
        let sr = self.sample_rate;
        self.bands[0].set_low_shelf(sr, BAND_FREQUENCIES_HZ[0], self.gains_db[0]);
        self.bands[1].set_peaking(sr, BAND_FREQUENCIES_HZ[1], 1.15, self.gains_db[1]);
        self.bands[2].set_peaking(sr, BAND_FREQUENCIES_HZ[2], 1.15, self.gains_db[2]);
        self.bands[3].set_peaking(sr, BAND_FREQUENCIES_HZ[3], 1.15, self.gains_db[3]);
        self.bands[4].set_high_shelf(sr, BAND_FREQUENCIES_HZ[4], self.gains_db[4]);
        let bass_db = self.bass_boost_strength * 9.0;
        self.bass_filter.set_low_shelf(sr, BASS_BOOST_FREQ_HZ, bass_db);
    }

    /// Processes interleaved 16-bit signed PCM frames in-place with soft limiter protection.
    pub fn process_pcm16_in_place(&mut self, samples: &mut [i16]) {
        if !self.enabled || self.channels == 0 {
            return;
        }
        let ch_count = self.channels;
        for (idx, sample) in samples.iter_mut().enumerate() {
            let ch = idx % ch_count;
            let mut x = (*sample as f64) / 32768.0;
            for band in &mut self.bands {
                x = band.process_sample(ch, x);
            }
            if self.bass_boost_strength > 0.01 {
                x = self.bass_filter.process_sample(ch, x);
            }
            // Gentle tanh soft-clipping to eliminate harsh digital distortion on heavy boost
            if x.abs() > 0.92 {
                x = (x * 1.05).tanh() * 0.98;
            }
            let clamped = (x * 32767.0).clamp(-32768.0, 32767.0);
            *sample = clamped as i16;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bypass_when_disabled_preserves_signal() {
        let mut eq = EqualizerPipeline::new(48000, 2);
        let original = vec![1000i16, -2000, 12000, -15000];
        let mut buf = original.clone();
        eq.process_pcm16_in_place(&mut buf);
        assert_eq!(buf, original);
    }

    #[test]
    fn bass_boost_amplifies_low_frequency_sine() {
        let mut eq = EqualizerPipeline::new(48000, 1);
        eq.update_params(true, [8.0, 0.0, 0.0, 0.0, 0.0], 0.8);
        let mut buf: Vec<i16> = (0..1024)
            .map(|n| ((2.0 * PI * 60.0 * n as f64 / 48000.0).sin() * 6000.0) as i16)
            .collect();
        let rms_before: f64 = buf.iter().map(|&s| (s as f64).powi(2)).sum::<f64>().sqrt();
        eq.process_pcm16_in_place(&mut buf);
        let rms_after: f64 = buf.iter().map(|&s| (s as f64).powi(2)).sum::<f64>().sqrt();
        assert!(rms_after > rms_before * 1.4);
    }
}
