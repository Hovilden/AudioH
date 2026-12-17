//! Lightweight real-time spectrum for the desktop waveform.
//!
//! This is a small radix-2 FFT (no extra crate), inspired by Crimson.Hov's
//! spectrum analyzer. The sender feeds it the same 20 ms PCM frames it encodes
//! for Opus. It only computes when the window is visible and a phone is
//! connected, so the hidden app does no FFT work.

use std::collections::VecDeque;
use std::time::{Duration, Instant};

use crate::audio::OUTPUT_SAMPLE_RATE;

// 1024 samples at 48 kHz = ~21 ms. Short enough to stay visibly in rhythm
// with the speakers, long enough to resolve the low bands.
const FFT_SIZE: usize = 1024;
pub const BANDS: usize = 40;
const MIN_HZ: f32 = 35.0;
const MAX_HZ: f32 = 16_000.0;
const MIN_DB: f32 = -72.0;
const MAX_DB: f32 = -6.0;
const LEVEL_MIN_DB: f32 = -55.0;
const LEVEL_MAX_DB: f32 = -5.0;
// The capture callback usually delivers 10 ms chunks. Recompute every 16 ms
// so every rendered frame has a fresh spectrum; the 1024-point FFT is cheap.
const CALC_INTERVAL: Duration = Duration::from_millis(16);

pub struct Analyzer {
    samples: VecDeque<f32>,
    last_calc: Option<Instant>,
    bands: [f32; BANDS],
    level: f32,
}

impl Default for Analyzer {
    fn default() -> Self {
        Self::new()
    }
}

impl Analyzer {
    pub fn new() -> Self {
        Self {
            samples: VecDeque::with_capacity(FFT_SIZE * 2),
            last_calc: None,
            bands: [0.0; BANDS],
            level: 0.0,
        }
    }

    /// Feed interleaved stereo f32 samples. Returns a compact frame at ~30 fps.
    pub fn push(&mut self, interleaved: &[f32]) -> Option<(f32, [f32; BANDS])> {
        for chunk in interleaved.chunks_exact(2) {
            self.samples.push_back((chunk[0] + chunk[1]) * 0.5);
        }
        while self.samples.len() > FFT_SIZE * 2 {
            self.samples.pop_front();
        }
        if self.samples.len() < FFT_SIZE {
            return None;
        }
        if self
            .last_calc
            .is_some_and(|last| last.elapsed() < CALC_INTERVAL)
        {
            return None;
        }
        self.last_calc = Some(Instant::now());

        let start = self.samples.len() - FFT_SIZE;
        let mut window = [0.0f32; FFT_SIZE];
        for (slot, sample) in window.iter_mut().zip(self.samples.iter().skip(start)) {
            *slot = *sample;
        }
        let (bands, level) = analyze_window(&window);
        self.bands = bands;
        self.level = level;
        Some((round3(self.level), self.bands.map(round3)))
    }
}

fn round3(value: f32) -> f32 {
    (value * 1000.0).round() / 1000.0
}

fn db_to_unit(db: f32, min: f32, max: f32) -> f32 {
    ((db - min) / (max - min)).clamp(0.0, 1.0)
}

fn hann_window() -> &'static [f32] {
    static WINDOW: std::sync::OnceLock<Vec<f32>> = std::sync::OnceLock::new();
    WINDOW.get_or_init(|| {
        (0..FFT_SIZE)
            .map(|i| {
                let x = std::f32::consts::PI * 2.0 * i as f32 / (FFT_SIZE - 1) as f32;
                0.5 - 0.5 * x.cos()
            })
            .collect()
    })
}

fn band_ranges() -> &'static [(usize, usize)] {
    static RANGES: std::sync::OnceLock<Vec<(usize, usize)>> = std::sync::OnceLock::new();
    RANGES.get_or_init(|| {
        let bin_hz = OUTPUT_SAMPLE_RATE as f32 / FFT_SIZE as f32;
        let ratio = MAX_HZ / MIN_HZ;
        let mut out = Vec::with_capacity(BANDS);
        for band in 0..BANDS {
            let f0 = MIN_HZ * ratio.powf(band as f32 / BANDS as f32);
            let f1 = MIN_HZ * ratio.powf((band + 1) as f32 / BANDS as f32);
            let lo = ((f0 / bin_hz).floor() as usize).max(1);
            let hi = ((f1 / bin_hz).ceil() as usize)
                .max(lo + 1)
                .min(FFT_SIZE / 2);
            out.push((lo.min(FFT_SIZE / 2 - 1), hi));
        }
        out
    })
}

fn analyze_window(window: &[f32]) -> ([f32; BANDS], f32) {
    let mut re = [0.0f32; FFT_SIZE];
    let mut im = [0.0f32; FFT_SIZE];
    let hann = hann_window();
    let mut sum_sq = 0.0f64;
    for i in 0..FFT_SIZE.min(window.len()) {
        let sample = window[i];
        sum_sq += (sample as f64) * (sample as f64);
        re[i] = sample * hann[i];
    }
    fft(&mut re, &mut im);

    let scale = 2.0 / FFT_SIZE as f32;
    let mut bands = [0.0f32; BANDS];
    for (band, (lo, hi)) in band_ranges().iter().copied().enumerate() {
        let mut sum = 0.0f32;
        let mut count = 0usize;
        for k in lo..hi {
            let magnitude = (re[k] * re[k] + im[k] * im[k]).sqrt() * scale;
            sum += magnitude;
            count += 1;
        }
        let average = if count > 0 { sum / count as f32 } else { 0.0 };
        let db = 20.0 * average.max(1e-9).log10();
        bands[band] = db_to_unit(db, MIN_DB, MAX_DB);
    }

    let rms = (sum_sq / FFT_SIZE as f64).sqrt() as f32;
    let level_db = 20.0 * rms.max(1e-9).log10();
    (bands, db_to_unit(level_db, LEVEL_MIN_DB, LEVEL_MAX_DB))
}

/// Iterative Cooley-Tukey FFT, in place. `re`/`im` must be a power of two.
fn fft(re: &mut [f32], im: &mut [f32]) {
    let n = re.len();
    debug_assert!(n.is_power_of_two());
    if n <= 1 {
        return;
    }

    let mut j = 0usize;
    for i in 1..n {
        let mut bit = n >> 1;
        while j & bit != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j ^= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }

    let mut len = 2usize;
    while len <= n {
        let angle = -2.0 * std::f32::consts::PI / len as f32;
        let w_len_re = angle.cos();
        let w_len_im = angle.sin();
        let half = len / 2;
        let mut start = 0usize;
        while start < n {
            let mut w_re = 1.0f32;
            let mut w_im = 0.0f32;
            for k in 0..half {
                let i = start + k;
                let j = i + half;
                let u_re = re[i];
                let u_im = im[i];
                let v_re = re[j] * w_re - im[j] * w_im;
                let v_im = re[j] * w_im + im[j] * w_re;
                re[i] = u_re + v_re;
                im[i] = u_im + v_im;
                re[j] = u_re - v_re;
                im[j] = u_im - v_im;
                let next_re = w_re * w_len_re - w_im * w_len_im;
                w_im = w_re * w_len_im + w_im * w_len_re;
                w_re = next_re;
            }
            start += len;
        }
        len <<= 1;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(freq: f32) -> Vec<f32> {
        (0..FFT_SIZE)
            .map(|i| {
                (2.0 * std::f32::consts::PI * freq * i as f32 / OUTPUT_SAMPLE_RATE as f32).sin()
                    * 0.8
            })
            .collect()
    }

    #[test]
    fn detects_a_tone_peak() {
        let (bands, level) = analyze_window(&tone(440.0));
        let max_index = bands
            .iter()
            .enumerate()
            .max_by(|a, b| a.1.total_cmp(b.1))
            .map(|(index, _)| index)
            .unwrap();
        assert!((13..=20).contains(&max_index), "peak in band {max_index}");
        assert!(level > 0.2, "level {level}");
    }

    #[test]
    fn silence_is_zero() {
        let (bands, level) = analyze_window(&[0.0; FFT_SIZE]);
        assert!(bands.iter().all(|band| *band == 0.0));
        assert_eq!(level, 0.0);
    }

    #[test]
    fn fft_of_one_sample_is_unchanged() {
        let mut re = [1.0f32];
        let mut im = [0.0f32];
        fft(&mut re, &mut im);
        assert_eq!(re, [1.0]);
        assert_eq!(im, [0.0]);
    }

    #[test]
    fn bands_cover_the_spectrum() {
        let ranges = band_ranges();
        assert_eq!(ranges.len(), BANDS);
        for (lo, hi) in ranges {
            assert!(*lo >= 1);
            assert!(hi <= &(FFT_SIZE / 2));
            assert!(lo < hi);
        }
    }
}
