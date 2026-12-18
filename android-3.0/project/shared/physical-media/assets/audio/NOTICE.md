# Emufii startup sounds

Emufii created these eleven effects for the launch animation. They evoke
cartridges, sliding rails, hinges, latches, disc trays and spindle motors.
The generator uses seeded noise, oscillators and filters. It reads no samples
and uses no console recordings or startup melodies.

The sounds and generator are available under the project's AGPL-3.0 license.
To regenerate the stereo 44.1 kHz, 16-bit PCM files, install NumPy and SciPy
and run this command from the source root.

```sh
python tools/startup-sounds/generate.py --out shared/physical-media/assets/audio
```

For an audition, use a separate output directory and add `--reel`. The
generator prints the start time of each cue in `startup-preview.wav`.
