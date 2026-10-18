//! Capture du micro par défaut, convertie en mono 16 kHz.

use super::resample::{to_mono, Resampler};
use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cpal::{FromSample, SizedSample, Stream};
use std::sync::mpsc::Sender;

/// Ouvre le micro et envoie le son converti sur `sink`. Le flux s'arrête quand il est détruit.
pub fn open_microphone(sink: Sender<Vec<f32>>) -> Result<Stream, String> {
    let host = cpal::default_host();
    let device = host
        .default_input_device()
        .ok_or("Aucun micro détecté. Vérifie qu'il est branché et autorisé dans les paramètres de confidentialité de Windows.")?;
    let config = device
        .default_input_config()
        .map_err(|e| format!("Micro inutilisable : {e}"))?;
    let channels = usize::from(config.channels());
    let rate = config.sample_rate();
    let format = config.sample_format();
    let stream_config: cpal::StreamConfig = config.into();
    let stream = match format {
        cpal::SampleFormat::F32 => build::<f32>(&device, &stream_config, channels, rate, sink),
        cpal::SampleFormat::I16 => build::<i16>(&device, &stream_config, channels, rate, sink),
        cpal::SampleFormat::U16 => build::<u16>(&device, &stream_config, channels, rate, sink),
        cpal::SampleFormat::I32 => build::<i32>(&device, &stream_config, channels, rate, sink),
        other => return Err(format!("Format de micro non pris en charge : {other}")),
    }?;
    stream.play().map_err(|e| format!("Impossible de démarrer le micro : {e}"))?;
    Ok(stream)
}

fn build<T>(
    device: &cpal::Device,
    config: &cpal::StreamConfig,
    channels: usize,
    rate: u32,
    sink: Sender<Vec<f32>>,
) -> Result<Stream, String>
where
    T: SizedSample,
    f32: FromSample<T>,
{
    let mut resampler = Resampler::new(rate);
    device
        .build_input_stream(
            *config,
            move |data: &[T], _: &cpal::InputCallbackInfo| {
                let samples: Vec<f32> = data.iter().map(|&s| s.to_sample::<f32>()).collect();
                let converted = resampler.process(&to_mono(&samples, channels));
                if !converted.is_empty() {
                    // Si le récepteur a disparu, l'écoute est en train de s'arrêter : rien à faire.
                    let _ = sink.send(converted);
                }
            },
            |error| eprintln!("Erreur du micro : {error}"),
            None,
        )
        .map_err(|e| format!("Impossible d'ouvrir le micro : {e}"))
}
