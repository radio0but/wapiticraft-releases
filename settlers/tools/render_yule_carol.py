#!/usr/bin/env python3
"""Render the public-domain RC Digital MIDI to original wordless voices."""
import math
from pathlib import Path
import struct
import subprocess
import tempfile
import wave

root = Path(__file__).resolve().parents[1]
data = (root / 'media-source/o-christmas-tree-rc-digital.mid').read_bytes()
assert data[:4] == b'MThd'
kind, tracks, division = struct.unpack_from('>HHH', data, 8)
assert kind == 1 and 0 < division < 0x8000
pos = 8 + struct.unpack_from('>I', data, 4)[0]
song = []
tempo = 500000
for track in range(tracks):
    assert data[pos:pos+4] == b'MTrk'
    size = struct.unpack_from('>I', data, pos+4)[0]
    pos += 8
    end = pos + size
    tick = 0
    running = None
    held = {}
    def read_vlq():
        global pos
        val = 0
        for _ in range(4):
            b = data[pos]
            pos += 1
            val = (val << 7) | (b & 127)
            if b < 128:
                return val
        raise ValueError('Invalid MIDI delta')
    while pos < end:
        tick += read_vlq()
        status = data[pos]
        if status >= 128:
            pos += 1
            running = status if status < 240 else None
        elif running is not None:
            status = running
        else:
            raise ValueError('Missing status')
        if status == 255:
            meta = data[pos]
            pos += 1
            n = read_vlq()
            if meta == 81:
                assert tick == 0 and n == 3, 'This arrangement must keep a constant tempo'
                tempo = int.from_bytes(data[pos:pos+n], 'big')
            pos += n
        elif status in (240, 247):
            length = read_vlq()
            pos += length
        else:
            command = status & 240
            pitch = data[pos]
            pos += 1
            if command in (192, 208):
                continue
            velocity = data[pos]
            pos += 1
            key = (status & 15, pitch)
            if command == 144 and velocity:
                held[key] = (tick, velocity)
            elif (command == 128 or command == 144) and key in held:
                start, volume = held.pop(key)
                song.append((track, pitch, start, tick, volume))
sec = tempo / (division * 1e6)
melody = sorted((n for n in song if n[0] == 1), key=lambda n:n[2])
cut = max(note[3] for note in song)
rate = 24000
length = round((cut*sec+.30)*rate)
mix = [0.] * length
harmonics = (1., .26, .68, .17, .10, .08)
for track,pitch,start,stop,velocity in song:
    if start >= cut:
        continue
    length = round(((min(cut,stop)-start)*sec+.085)*rate)
    offset = round(start*sec*rate)
    for singer,detune in enumerate((-.003, .002) if track == 1 else (.001,)):
        hz = 440*2**((pitch-69)/12)*(1+detune)
        gain = (.074 if track == 1 else .054)*(velocity/112)
        for i in range(min(length, len(mix)-offset)):
            t = i/rate
            envelope = min(1.,t/.065,(length-i)/(.14*rate))
            phase = math.tau*hz*t+.19*math.sin(math.tau*(4.0+singer*.43)*t+track)+singer
            mix[offset+i] += gain*envelope*sum(g*math.sin((k+1)*phase) for k,g in enumerate(harmonics))
for i in range(len(mix)-1, 1200, -1):
    mix[i] += .12*mix[i-1152]
normal = .68 / max(map(abs,mix))
sound = root/'src/main/resources/assets/wapiticraft_settlers/sounds/winter/melody.ogg'
with tempfile.NamedTemporaryFile(suffix='.wav') as wav:
    with wave.open(wav.name,'wb') as w:
        w.setparams((1, 2, rate, 0, 'NONE', 'not compressed'))
        w.writeframes(b''.join(struct.pack('<h',round(32767*x*normal)) for x in mix))
    subprocess.run(['ffmpeg','-v','error','-y','-i',wav.name,'-c:a','libvorbis','-q:a','4',str(sound)],check=True)
print(f'{len(mix)/rate:.2f}s')
