"""Assembles the README animations from the frames that render.mjs captured.

    pip install pillow
    python3 gifs.py FRAMES_DIR OUTPUT_DIR

FRAMES_DIR must hold a whole loop captured at 20 frames a second. Writes dash-demo.gif and the four short
clips beside it.
"""
import glob
import os
import sys

from PIL import Image

FPS = 20
# name: (first second, last second, crop box in the 1000 x 600 frame or None, output width)
CLIPS = {
    'dash-demo': (0, 24, None, 800),
    'clip-directions': (3.6, 8.2, (150, 300, 850, 500), 560),
    'clip-next': (7.9, 10.6, (150, 300, 850, 500), 560),
    'clip-previous': (19.9, 22.6, (150, 300, 850, 500), 560),
    'clip-volume': (12.7, 17.2, (150, 300, 850, 500), 560),
}


def build(files, start, end, crop, width, out):
    frames, durations, last = [], [], None
    for path in files[round(start * FPS):round(end * FPS)]:
        image = Image.open(path).convert('RGB')
        if crop:
            image = image.crop(crop)
        if image.width != width:
            image = image.resize((width, round(image.height * width / image.width)), Image.LANCZOS)
        raw = image.tobytes()
        if raw == last:  # An unchanged frame only lasts longer.
            durations[-1] += 1000 // FPS
            continue
        last = raw
        frames.append(image)
        durations.append(1000 // FPS)
    # One palette for the whole clip keeps colors steady between frames.
    picks = frames[::max(1, len(frames) // 24)][:24]
    sheet = Image.new('RGB', (frames[0].width, frames[0].height * len(picks)))
    for i, image in enumerate(picks):
        sheet.paste(image, (0, i * image.height))
    palette = sheet.quantize(colors=128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
    quantized = [image.quantize(palette=palette, dither=Image.Dither.NONE) for image in frames]
    quantized[0].save(out, save_all=True, append_images=quantized[1:], duration=durations, loop=0,
                      optimize=True, disposal=1)
    print(os.path.basename(out), len(frames), 'frames', os.path.getsize(out) // 1024, 'KB')


if __name__ == '__main__':
    source, target = sys.argv[1], sys.argv[2]
    paths = sorted(glob.glob(os.path.join(source, '[0-9]*.png')))
    for name, (start, end, crop, width) in CLIPS.items():
        build(paths, start, end, crop, width, os.path.join(target, name + '.gif'))
