import assert from 'node:assert/strict';
import test from 'node:test';
import { singleCues, stackedCues } from '../src/profiles.js';

for (const cues of [singleCues, stackedCues]) {
  test(cues.name + ' keeps the cartridge sounds without a console startup', () => {
    const sequence = cues(false, true);
    assert.deepEqual(sequence.map(cue => cue.name), ['lift', 'card-touch', 'card-seat']);
    assert.ok(sequence[0].at < sequence[1].at && sequence[1].at < sequence[2].at);
    assert.deepEqual(cues(true).map(cue => cue.name), ['lift']);
    assert.ok(!cues(false).some(cue => cue.name === 'boot'));
  });
}
