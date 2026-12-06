#!/usr/bin/env python3
"""
Generate CUPS Raster v2 test streams and inspect Gutenprint 5.3.x output
for Canon PIXMA MP287, G2000/G2010, and sibling BJRaster3 models.
"""
import os
import re
import shutil
import struct
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT_DIR = ROOT / "tools" / "out"
PPD_DIR = OUT_DIR / "ppds"

CUPS_CSPACE_W = 0
CUPS_CSPACE_RGB = 1
CUPS_CSPACE_K = 3
CUPS_CSPACE_SRGB = 19
CUPS_CSPACE_SW = 18


def find_bin(candidates):
    for p in candidates:
        if os.path.exists(p) and os.access(p, os.X_OK):
            return p
        w = shutil.which(p)
        if w:
            return w
    return None


def make_cups_raster_v2(
    width_px: int,
    height_px: int,
    dpi_x: int,
    dpi_y: int,
    page_w_pt: int,
    page_h_pt: int,
    page_size_name: str,
    color_space: int,
    bits_per_color: int,
    num_colors: int,
    media_type: str = "Plain",
    cups_compression: int = 0,
) -> bytes:
    bits_per_pixel = bits_per_color * num_colors
    bytes_per_line = (width_px * bits_per_pixel + 7) // 8

    def cstr(s: str, n: int = 64) -> bytes:
        b = s.encode("ascii")[: n - 1]
        return b + b"\x00" * (n - len(b))

    hdr = bytearray(1796)
    hdr[0:64] = cstr("")  # MediaClass
    hdr[64:128] = cstr("")  # MediaColor
    hdr[128:192] = cstr(media_type)  # MediaType
    hdr[192:256] = cstr("")  # OutputType

    # 42 uint32 fields starting at offset 256
    u32 = [0] * 42
    u32[5] = dpi_x  # HWResolution[0]
    u32[6] = dpi_y  # HWResolution[1]
    u32[7] = 0
    u32[8] = 0
    u32[9] = page_w_pt
    u32[10] = page_h_pt
    u32[21] = 1  # NumCopies
    u32[24] = page_w_pt  # PageSize[0]
    u32[25] = page_h_pt  # PageSize[1]
    u32[29] = width_px  # cupsWidth
    u32[30] = height_px  # cupsHeight
    u32[32] = bits_per_color  # cupsBitsPerColor
    u32[33] = bits_per_pixel  # cupsBitsPerPixel
    u32[34] = bytes_per_line  # cupsBytesPerLine
    u32[35] = 0  # CUPS_ORDER_CHUNKED
    u32[36] = color_space  # cupsColorSpace
    u32[37] = cups_compression  # cupsCompression
    u32[41] = num_colors  # cupsNumColors
    struct.pack_into(">42I", hdr, 256, *u32)

    struct.pack_into(">f", hdr, 424, 1.0)
    struct.pack_into(">2f", hdr, 428, float(page_w_pt), float(page_h_pt))
    struct.pack_into(">4f", hdr, 436, 0.0, 0.0, float(page_w_pt), float(page_h_pt))
    hdr[1668:1732] = cstr("perceptual")
    hdr[1732:1796] = cstr(page_size_name)

    # Pixel payload: mostly white with a small dark/color pattern near top-left
    # so Gutenprint emits actual non-empty raster blocks without taking long.
    row_white = b"\xff" * bytes_per_line
    row_pattern = bytearray(row_white)
    for x in range(min(32, width_px)):
        if num_colors == 3:
            row_pattern[x * 3 + 0] = 0x10 if x < 16 else 0xFF
            row_pattern[x * 3 + 1] = 0x80 if x < 24 else 0xFF
            row_pattern[x * 3 + 2] = 0xE0 if x < 8 else 0x20
        else:
            row_pattern[x] = 0x00 if x < 16 else 0x80

    data = bytearray(b"RaS2")
    data.extend(hdr)
    for y in range(height_px):
        if 80 <= y < 96:
            data.extend(row_pattern)
        else:
            data.extend(row_white)
    return bytes(data)


def parse_canon_stream(raw: bytes):
    i = 0
    n = len(raw)
    events = []
    f_count = 0
    while i < n:
        if raw[i : i + 5] == b"<?xml":
            end = raw.find(b"</cmd>", i)
            if end == -1:
                events.append(("XML_RAW", raw[i:].decode("utf-8", "replace")))
                break
            end += 6
            events.append(("XML", raw[i:end].decode("utf-8", "replace")))
            i = end
        elif raw[i : i + 3] == b"\x1b[K":
            # ESC [K len_le16 ...
            if i + 5 <= n:
                ln = struct.unpack_from("<H", raw, i + 3)[0]
                hdr = raw[i : i + 5 + ln]
                i += 5 + ln
                if hdr == b"\x1b[K\x02\x00\x00\x1f":
                    end = raw.find(b"BJLEND\n", i)
                    if end != -1:
                        end += len(b"BJLEND\n")
                        events.append(("BJL", raw[i:end].decode("ascii", "replace").strip()))
                        i = end
                        continue
                events.append(("ESC_BRACKET_K", hdr.hex(" ")))
            else:
                break
        elif raw[i : i + 2] == b"\x1b(":
            cmd = chr(raw[i + 2])
            ln = struct.unpack_from("<H", raw, i + 3)[0]
            payload = raw[i + 5 : i + 5 + ln]
            i += 5 + ln
            if cmd == "F":
                f_count += 1
                if f_count <= 4:
                    events.append((f"ESC_(F#{f_count}", f"len={ln} first24={payload[:24].hex(' ')}"))
            else:
                extra = ""
                if cmd == "L":
                    extra = f" ascii={payload.decode('ascii', 'replace')!r}"
                elif cmd == "d" and len(payload) == 4:
                    y_dpi, x_dpi = struct.unpack(">HH", payload)
                    extra = f" (y_dpi={y_dpi}, x_dpi={x_dpi})"
                elif cmd == "p" and len(payload) >= 46:
                    fields = {
                        "plen": struct.unpack_from(">H", payload, 0)[0],
                        "pw": struct.unpack_from(">H", payload, 4)[0],
                        "unit": struct.unpack_from(">H", payload, 12)[0],
                        "left": struct.unpack_from(">I", payload, 14)[0],
                        "top": struct.unpack_from(">I", payload, 18)[0],
                        "aw": struct.unpack_from(">I", payload, 22)[0],
                        "ah": struct.unpack_from(">I", payload, 26)[0],
                        "paper_w": struct.unpack_from(">I", payload, 38)[0],
                        "paper_h": struct.unpack_from(">I", payload, 42)[0],
                    }
                    extra = f" {fields}"
                events.append((f"ESC_({cmd}", f"len={ln} hex={payload.hex(' ')}{extra}"))
        elif raw[i : i + 2] == b"\x1b@":
            events.append(("ESC_@", "1b 40"))
            i += 2
        elif raw[i : i + 1] == b"\x0c":
            events.append(("FF", f"0c (after {f_count} ESC (F blocks)"))
            i += 1
        else:
            events.append(("BYTE", f"@{i}: 0x{raw[i]:02x}"))
            i += 1
    if f_count > 4:
        events.append(("ESC_(F_TOTAL", f"{f_count} blocks total"))
    return events


def run_case(rastertogutenprint, ppd_path: Path, name: str, options: str, paper_w_pt: int, paper_h_pt: int, dpi: int, page_size_name: str, color: bool, cups_compression: int):
    w_px = int(round(paper_w_pt * dpi / 72.0))
    h_px = int(round(paper_h_pt * dpi / 72.0))
    if color:
        ras = make_cups_raster_v2(w_px, h_px, dpi, dpi, paper_w_pt, paper_h_pt, page_size_name, CUPS_CSPACE_RGB, 8, 3, cups_compression=cups_compression)
    else:
        ras = make_cups_raster_v2(w_px, h_px, dpi, dpi, paper_w_pt, paper_h_pt, page_size_name, CUPS_CSPACE_W, 8, 1, cups_compression=cups_compression)

    env = os.environ.copy()
    env["PPD"] = str(ppd_path)
    proc = subprocess.run(
        [rastertogutenprint, "1", "user", "test", "1", options],
        input=ras,
        capture_output=True,
        env=env,
        timeout=60,
    )
    print(f"\n==================== {name} ====================")
    print(f"Options: {options} (cupsCompression={cups_compression}) | exit={proc.returncode} | stdout={len(proc.stdout)} bytes")
    if proc.returncode != 0:
        print("STDERR:", proc.stderr.decode("utf-8", "replace"))
        return
    out_file = OUT_DIR / f"{name}.prn"
    out_file.write_bytes(proc.stdout)
    for tag, detail in parse_canon_stream(proc.stdout):
        print(f"  {tag:14s}: {detail}")


def main():
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    PPD_DIR.mkdir(parents=True, exist_ok=True)

    rastertogutenprint = find_bin([
        "/usr/lib/cups/filter/rastertogutenprint.5.3",
        "/usr/lib/cups/filter/rastertogutenprint.5.2",
        "rastertogutenprint.5.3",
    ])
    gutenprint_drv = find_bin([
        "/usr/lib/cups/driver/gutenprint.5.3",
        "gutenprint.5.3",
    ])
    if not rastertogutenprint or not gutenprint_drv:
        print(f"Missing tools: rastertogutenprint={rastertogutenprint}, driver={gutenprint_drv}", file=sys.stderr)
        sys.exit(1)

    print(f"Using rastertogutenprint={rastertogutenprint}")
    print(f"Using driver={gutenprint_drv}")

    drivers = ["bjc-PIXMA-MP287", "bjc-MP280-series", "bjc-G2000-series", "bjc-G1000-series", "bjc-PIXMA-iP2700"]
    for drv in drivers:
        ppd_out = PPD_DIR / f"{drv}.ppd"
        res = subprocess.run([gutenprint_drv, "cat", f"gutenprint.5.3://{drv}/expert"], capture_output=True, check=True)
        ppd_out.write_bytes(res.stdout)
    ppds = sorted(PPD_DIR.glob("*.ppd*"))
    print("Generated PPDs:", [p.name for p in ppds])

    def find_ppd(substr):
        for p in ppds:
            if substr in p.name:
                return p
        raise FileNotFoundError(f"No PPD matching {substr}")

    mp287_ppd = find_ppd("MP287")
    g2000_ppd = find_ppd("G2000")

    # Run MP287 test cases
    run_case(rastertogutenprint, mp287_ppd, "mp287_300_color_a4", "PageSize=A4 ColorModel=RGB Resolution=300dpi", 595, 842, 300, "A4", True, 4)
    run_case(rastertogutenprint, mp287_ppd, "mp287_600_color_a4", "PageSize=A4 ColorModel=RGB Resolution=602x600dpi", 595, 842, 600, "A4", True, 2)
    run_case(rastertogutenprint, mp287_ppd, "mp287_300_mono_a4", "PageSize=A4 ColorModel=Gray Resolution=302x300dpi", 595, 842, 300, "A4", False, 9)
    run_case(rastertogutenprint, mp287_ppd, "mp287_600_mono_a4", "PageSize=A4 ColorModel=Gray Resolution=605x600dpi", 595, 842, 600, "A4", False, 7)

    # Run G2000/G2010 test cases
    run_case(rastertogutenprint, g2000_ppd, "g2000_300_color_a4", "PageSize=A4 ColorModel=RGB Resolution=300dpi", 595, 842, 300, "A4", True, 3)
    run_case(rastertogutenprint, g2000_ppd, "g2000_600_color_a4", "PageSize=A4 ColorModel=RGB Resolution=602x600dpi", 595, 842, 600, "A4", True, 2)
    run_case(rastertogutenprint, g2000_ppd, "g2000_300_mono_a4", "PageSize=A4 ColorModel=Gray Resolution=300dpi", 595, 842, 300, "A4", False, 3)
    run_case(rastertogutenprint, g2000_ppd, "g2000_600_mono_a4", "PageSize=A4 ColorModel=Gray Resolution=602x600dpi", 595, 842, 600, "A4", False, 2)
    run_case(rastertogutenprint, g2000_ppd, "g2000_600_color_letter", "PageSize=Letter ColorModel=RGB Resolution=602x600dpi", 612, 792, 600, "Letter", True, 2)
    run_case(rastertogutenprint, g2000_ppd, "g2000_600_color_4x6", "PageSize=w288h432 ColorModel=RGB Resolution=602x600dpi", 288, 432, 600, "w288h432", True, 2)


if __name__ == "__main__":
    main()
