# Synthetic EXIF check: a stored-landscape JPEG tagged orientation=6
# must display as portrait after transpose, matching ExifMath swapsDims(6).
from PIL import Image, ImageOps
import io, os
img = Image.new('RGB', (400, 200), (255, 255, 255))
exif = Image.Exif()
exif[274] = 6  # Orientation = rotate 90 CW
path = os.path.join(os.path.dirname(__file__), 'exif6-sample.jpg')
img.save(path, exif=exif)
back = Image.open(path)
tag = back.getexif().get(274)
shown = ImageOps.exif_transpose(back)
print('stored size', back.size, 'orientation tag', tag, 'display size', shown.size)
assert tag == 6
assert back.size == (400, 200) and shown.size == (200, 400)
print('PASS EXIF orientation 6 sample: stored 400x200 displays 200x400')
