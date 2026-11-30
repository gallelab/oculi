#!/usr/bin/env python3
"""Download the official eBird Record Format (Extended) template and derive its column order."""

from __future__ import annotations

import argparse
import csv
import io
import json
import struct
from pathlib import Path

from oculi_common import ASSETS_DIR, CACHE_DIR, http_get_bytes, sha256_bytes

OFFICIAL_EBIRD_TEMPLATE_URL = "https://support.ebird.org/helpdesk/attachments/48005421473"
OFFICIAL_EBIRD_ARTICLE_URL = (
    "https://support.ebird.org/en/support/solutions/articles/48000907878-upload-spreadsheet-data-to-ebird"
)

REQUIRED_CORE_FIELDS = {
    "Common Name",
    "Genus",
    "Species",
    "Number",
    "Species Comments",
    "Location Name",
    "Latitude",
    "Longitude",
    "Date",
    "Start Time",
    "State/Province",
    "Country Code",
    "Protocol",
    "Submission Comments",
}


def _parse_xls_row0_xlrd(raw: bytes) -> list[str]:
    import xlrd  # type: ignore

    book = xlrd.open_workbook(file_contents=raw)
    sheet = book.sheet_by_index(0)
    cols: list[str] = []
    for col_idx in range(sheet.ncols):
        val = str(sheet.cell_value(0, col_idx)).strip()
        if val:
            cols.append(val)
    return cols


def _parse_xls_row0_biff8_stdlib(raw: bytes) -> list[str]:
    """Pure-stdlib OLE2 + BIFF8 SST/LABELSST row-0 reader when xlrd is not installed."""
    if raw[:8] != b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1":
        text = raw.decode("utf-8-sig")
        return [c.strip() for c in next(csv.reader(io.StringIO(text))) if c.strip()]

    sector_shift = struct.unpack_from("<H", raw, 30)[0]
    sector_size = 1 << sector_shift
    first_dir_sec = struct.unpack_from("<I", raw, 48)[0]
    difat = list(struct.unpack_from("<109I", raw, 76))
    fat: list[int] = []
    for sec in difat:
        if sec >= 0xFFFFFFFE:
            break
        off = 512 + sec * sector_size
        fat.extend(struct.unpack_from(f"<{sector_size // 4}I", raw, off))

    def read_chain(start_sec: int) -> bytes:
        out = bytearray()
        sec = start_sec
        visited: set[int] = set()
        while sec < 0xFFFFFFFE and sec not in visited:
            visited.add(sec)
            off = 512 + sec * sector_size
            out.extend(raw[off : off + sector_size])
            sec = fat[sec]
        return bytes(out)

    dir_bytes = read_chain(first_dir_sec)
    workbook_stream = b""
    for off in range(0, len(dir_bytes), 128):
        entry = dir_bytes[off : off + 128]
        name_len = struct.unpack_from("<H", entry, 64)[0]
        if name_len < 2:
            continue
        name = entry[: name_len - 2].decode("utf-16le", errors="ignore")
        if name.lower() in ("workbook", "book"):
            start_sec = struct.unpack_from("<I", entry, 116)[0]
            stream_size = struct.unpack_from("<I", entry, 120)[0]
            workbook_stream = read_chain(start_sec)[:stream_size]
            break

    if not workbook_stream:
        raise ValueError("Could not locate Workbook stream inside official eBird XLS template.")

    sst: list[str] = []
    row0_cells: dict[int, str] = {}
    pos = 0
    in_first_sheet = False
    bof_count = 0

    while pos + 4 <= len(workbook_stream):
        rec_id, rec_len = struct.unpack_from("<HH", workbook_stream, pos)
        pos += 4
        rec_data = workbook_stream[pos : pos + rec_len]
        pos += rec_len

        if rec_id == 0x0809:  # BOF
            bof_count += 1
            if bof_count == 2:
                in_first_sheet = True
            elif bof_count > 2:
                break
        elif rec_id == 0x00FC:  # SST (with possible CONTINUE 0x003C records)
            chunks = [rec_data]
            while pos + 4 <= len(workbook_stream):
                next_id, next_len = struct.unpack_from("<HH", workbook_stream, pos)
                if next_id != 0x003C:
                    break
                pos += 4
                chunks.append(workbook_stream[pos : pos + next_len])
                pos += next_len
            sst = _decode_biff8_sst(chunks)
        elif in_first_sheet and rec_id == 0x00FD and len(rec_data) >= 10:  # LABELSST
            row, col, _xf, sst_idx = struct.unpack_from("<HHHI", rec_data, 0)
            if row == 0 and 0 <= sst_idx < len(sst):
                val = sst[sst_idx].strip()
                if val:
                    row0_cells[col] = val

    return [row0_cells[c] for c in sorted(row0_cells.keys())]


def _decode_biff8_sst(chunks: list[bytes]) -> list[str]:
    if not chunks:
        return []
    unique_strings = struct.unpack_from("<I", chunks[0], 4)[0]
    c_idx = 0
    off = 8
    strings: list[str] = []

    def ensure_bytes(n: int) -> None:
        nonlocal c_idx, off
        while c_idx < len(chunks) and off >= len(chunks[c_idx]):
            c_idx += 1
            off = 0
        if c_idx >= len(chunks):
            raise EOFError("Unexpected end of BIFF8 SST")

    for _ in range(unique_strings):
        ensure_bytes(3)
        char_count = struct.unpack_from("<H", chunks[c_idx], off)[0]
        flags = chunks[c_idx][off + 2]
        off += 3
        is_utf16 = bool(flags & 0x01)
        has_rich = bool(flags & 0x08)
        has_ext = bool(flags & 0x04)
        rich_runs = 0
        ext_size = 0
        if has_rich:
            rich_runs = struct.unpack_from("<H", chunks[c_idx], off)[0]
            off += 2
        if has_ext:
            ext_size = struct.unpack_from("<I", chunks[c_idx], off)[0]
            off += 4

        chars: list[str] = []
        rem = char_count
        while rem > 0:
            if off >= len(chunks[c_idx]):
                c_idx += 1
                is_utf16 = bool(chunks[c_idx][0] & 0x01)
                off = 1
            avail_bytes = len(chunks[c_idx]) - off
            step_chars = min(rem, avail_bytes // (2 if is_utf16 else 1))
            byte_len = step_chars * (2 if is_utf16 else 1)
            seg = chunks[c_idx][off : off + byte_len]
            off += byte_len
            chars.append(seg.decode("utf-16le" if is_utf16 else "latin1"))
            rem -= step_chars

        skip = rich_runs * 4 + ext_size
        while skip > 0:
            avail = len(chunks[c_idx]) - off
            take = min(skip, avail)
            off += take
            skip -= take
            if skip > 0:
                c_idx += 1
                off = 0

        strings.append("".join(chars))
    return strings


def extract_ebird_columns(raw: bytes) -> list[str]:
    try:
        cols = _parse_xls_row0_xlrd(raw)
    except ImportError:
        cols = _parse_xls_row0_biff8_stdlib(raw)
    missing = REQUIRED_CORE_FIELDS - set(cols)
    if missing:
        raise ValueError(f"Official eBird template missing expected core columns: {sorted(missing)}")
    return cols


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--out",
        type=Path,
        default=ASSETS_DIR / "ebird_record_format_columns.json",
        help="Destination JSON schema path.",
    )
    parser.add_argument(
        "--use-cache",
        action="store_true",
        help="Use cached template bytes in data/cache if already downloaded.",
    )
    args = parser.parse_args()

    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cached_xls = CACHE_DIR / "ebird_record_format_template.xls"
    if args.use_cache and cached_xls.exists():
        raw = cached_xls.read_bytes()
    else:
        raw = http_get_bytes(OFFICIAL_EBIRD_TEMPLATE_URL, timeout=30)
        cached_xls.write_bytes(raw)

    columns = extract_ebird_columns(raw)
    payload = {
        "format": "eBird Record Format (Extended)",
        "source_article_url": OFFICIAL_EBIRD_ARTICLE_URL,
        "template_url": OFFICIAL_EBIRD_TEMPLATE_URL,
        "template_sha256": sha256_bytes(raw),
        "header_included_in_export": False,
        "max_file_bytes": 1_000_000,
        "default_protocol": "Incidental",
        "default_comment": "ID asistida por IA (Oculi)",
        "columns": columns,
    }
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Derived {len(columns)} official eBird Record Format columns -> {args.out}")


if __name__ == "__main__":
    main()
