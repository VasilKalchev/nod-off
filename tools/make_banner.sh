#!/bin/sh
# Render the launcher banner from tools/banner.svg (needs ImageMagick with librsvg and the Inter font).
cd "$(dirname "$0")/.." && magick -background none tools/banner.svg -resize 320x180 res/drawable-xhdpi/banner.png
