#!/usr/bin/env python3
"""
Đồng bộ cộng dồn danh bạ quốc tịch tàu (ship_flags.json) từ Cảng vụ Hàng hải TP.HCM
cho kho GitHub LichTauTPHCM và app AI Điều Độ Sà Lan (v5.6.6+ • Rev 1.1).

Chỉ dùng thư viện chuẩn Python 3 (không cần pip install).
Chỉ thêm mới / cập nhật từ dữ liệu đọc được; KHÔNG xóa tàu cũ đã lưu.
Các mục có "manual": true luôn được giữ nguyên, không bị ghi đè.
"""

from __future__ import annotations

import datetime as dt
import json
import os
import re
import ssl
import sys
import unicodedata
import urllib.error
import urllib.request
from html.parser import HTMLParser
from pathlib import Path
from typing import Dict, List, Optional, Tuple

DEFAULT_URLS = [
    "https://cangvuhanghaitphcm.gov.vn/index.aspx?page=shipschedule&cat=3107",
]

OUTPUT_PATH = Path(os.getenv("SHIP_FLAGS_PATH", "ship_flags.json"))
SOURCE_URLS = [
    u.strip()
    for u in os.getenv("SCHEDULE_URLS", "").split(",")
    if u.strip()
] or DEFAULT_URLS

REQUEST_TIMEOUT = int(os.getenv("REQUEST_TIMEOUT", "25"))
USER_AGENT = (
    "Mozilla/5.0 (Linux; Android 14; Mobile) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/124.0.0.0 Mobile Safari/537.36"
)

DEFAULT_VN_PREFIXES = [
    "VIET THUAN", "DONG BAC", "HAI AN", "TRUONG THANH", "HOANG ANH", "VIET HAI",
    "THANH DAT", "THANH CONG", "PHUONG DONG", "VINASHIP", "VOSCO", "NOSCO",
    "BIEN DONG", "VINALINES", "TAN CANG", "PETROLIMEX", "SAI GON", "HA LONG",
    "HAI PHONG", "NAM PHAT", "PHUC THUAN", "AN BINH", "BINH MINH", "QUOC BAO",
    "HOA BINH", "DAI DUONG", "THAI BINH", "THANG LONG", "MINH KHANG", "GIA BAO",
    "PHU AN", "TIN NGHIA", "SONG THAO", "VIET LONG", "TIEN PHONG", "HOANG GIA",
]

COUNTRY_CODE_MAP = {
    "vn": "VN", "vnm": "VN", "viet nam": "VN", "vietnam": "VN",
    "viet": "VN", "noi dia": "VN", "tau viet": "VN", "v n": "VN",
    "pa": "PAN", "pan": "PAN", "panama": "PAN",
    "lr": "LBR", "lbr": "LBR", "liberia": "LBR",
    "mh": "MHL", "mhl": "MHL", "marshall islands": "MHL", "marshall": "MHL",
    "sg": "SGP", "sgp": "SGP", "singapore": "SGP",
    "hk": "HKG", "hkg": "HKG", "hong kong": "HKG", "hongkong": "HKG",
    "cn": "CHN", "chn": "CHN", "china": "CHN", "trung quoc": "CHN",
    "tw": "TWN", "twn": "TWN", "taiwan": "TWN", "dai loan": "TWN",
    "kr": "KOR", "kor": "KOR", "korea": "KOR", "south korea": "KOR", "han quoc": "KOR",
    "jp": "JPN", "jpn": "JPN", "japan": "JPN", "nhat ban": "JPN", "nhat": "JPN",
    "my": "MYS", "mys": "MYS", "malaysia": "MYS",
    "th": "THA", "tha": "THA", "thailand": "THA", "thai lan": "THA",
    "id": "IDN", "idn": "IDN", "indonesia": "IDN",
    "ph": "PHL", "phl": "PHL", "philippines": "PHL", "phi lip pin": "PHL",
    "mm": "MMR", "mmr": "MMR", "myanmar": "MMR",
    "kh": "KHM", "khm": "KHM", "cambodia": "KHM", "campuchia": "KHM",
    "in": "IND", "ind": "IND", "india": "IND", "an do": "IND",
    "cy": "CYP", "cyp": "CYP", "cyprus": "CYP", "sip": "CYP",
    "mt": "MLT", "mlt": "MLT", "malta": "MLT",
    "bs": "BHS", "bhs": "BHS", "bahamas": "BHS",
    "bz": "BLZ", "blz": "BLZ", "belize": "BLZ",
    "ag": "ATG", "atg": "ATG", "antigua": "ATG", "antigua and barbuda": "ATG",
    "tv": "TUV", "tuv": "TUV", "tuvalu": "TUV",
    "pw": "PLW", "plw": "PLW", "palau": "PLW",
    "vu": "VUT", "vut": "VUT", "vanuatu": "VUT",
    "sl": "SLE", "sle": "SLE", "sierra leone": "SLE",
    "mn": "MNG", "mng": "MNG", "mongolia": "MNG", "mong co": "MNG",
    "km": "COM", "com": "COM", "comoros": "COM",
    "kn": "KNA", "kna": "KNA", "st kitts": "KNA", "saint kitts": "KNA",
    "vc": "VCT", "vct": "VCT", "st vincent": "VCT", "saint vincent": "VCT",
    "tz": "TZA", "tza": "TZA", "tanzania": "TZA",
    "tg": "TGO", "tgo": "TGO", "togo": "TGO",
    "ru": "RUS", "rus": "RUS", "russia": "RUS", "nga": "RUS",
    "gr": "GRC", "grc": "GRC", "greece": "GRC", "hy lap": "GRC",
    "dk": "DNK", "dnk": "DNK", "denmark": "DNK", "dan mach": "DNK",
    "no": "NOR", "nor": "NOR", "norway": "NOR", "na uy": "NOR",
    "de": "DEU", "deu": "DEU", "germany": "DEU", "duc": "DEU",
    "fr": "FRA", "fra": "FRA", "france": "FRA", "phap": "FRA",
    "nl": "NLD", "nld": "NLD", "netherlands": "NLD", "ha lan": "NLD",
    "gb": "GBR", "gbr": "GBR", "uk": "GBR", "united kingdom": "GBR", "anh": "GBR",
    "us": "USA", "usa": "USA", "united states": "USA", "hoa ky": "USA", "nuoc my": "USA",
    "it": "ITA", "ita": "ITA", "italy": "ITA",
    "pt": "PRT", "prt": "PRT", "portugal": "PRT",
    "bd": "BGD", "bgd": "BGD", "bangladesh": "BGD",
    "pk": "PAK", "pak": "PAK", "pakistan": "PAK",
    "lk": "LKA", "lka": "LKA", "sri lanka": "LKA",
    "tr": "TUR", "tur": "TUR", "turkey": "TUR", "tho nhi ky": "TUR",
    "ae": "ARE", "are": "ARE", "uae": "ARE",
    "sa": "SAU", "sau": "SAU", "saudi arabia": "SAU",
    "au": "AUS", "aus": "AUS", "australia": "AUS", "uc": "AUS",
    "ck": "COK", "cok": "COK", "cook islands": "COK",
    "gw": "GNB", "gnb": "GNB", "guinea bissau": "GNB",
    "cm": "CMR", "cmr": "CMR", "cameroon": "CMR",
    "ga": "GAB", "gab": "GAB", "gabon": "GAB",
    "gq": "GNQ", "gnq": "GNQ", "equatorial guinea": "GNQ",
    "bb": "BRB", "brb": "BRB", "barbados": "BRB",
    "dm": "DMA", "dma": "DMA", "dominica": "DMA",
    "bm": "BMU", "bmu": "BMU", "bermuda": "BMU",
    "ky": "CYM", "cym": "CYM", "cayman": "CYM", "cayman islands": "CYM",
    "gi": "GIB", "gib": "GIB", "gibraltar": "GIB",
    "im": "IMN", "imn": "IMN", "isle of man": "IMN",
    "md": "MDA", "mda": "MDA", "moldova": "MDA",
    "ws": "WSM", "wsm": "WSM", "samoa": "WSM",
}


def strip_accent(text: str) -> str:
    nfkd = unicodedata.normalize("NFD", text or "")
    out = "".join(ch for ch in nfkd if unicodedata.category(ch) != "Mn")
    return out.replace("đ", "d").replace("Đ", "D").lower()


def clean_ws(text: str) -> str:
    return re.sub(r"\s+", " ", (text or "").replace("\xa0", " ")).strip()


def normalize_ship_key(name: str) -> str:
    s = strip_accent(name or "")
    s = re.sub(r"\s*\([^)]*(?:imo|mmsi|flag|call\s*sign|quoc\s*tich)[^)]*\)\s*", " ", s, flags=re.I)
    s = re.sub(r"\b(?:imo|mmsi)\s*[:#\-]?\s*\d{7,9}\b", " ", s, flags=re.I)
    s = re.sub(r"\s*\([a-z\s]{2,20}\)\s*$", "", s, flags=re.I)
    s = re.sub(r"^(?:tau\s*[:\-–]?|m/?v\s+|m/?t\s+)\s*", "", s, flags=re.I)
    s = re.sub(r"[^a-z0-9\-\s]", " ", s)
    return re.sub(r"\s+", " ", s).strip().upper()


def is_valid_ship_name(key: str) -> bool:
    if not key or len(key) < 2 or len(key) > 64:
        return False
    if re.fullmatch(r"[\d\-\s/]+", key):
        return False
    bad_exact = {
        "TEN TAU", "TAU", "SHIP", "VESSEL", "VESSEL NAME", "SHIP NAME",
        "STT", "TONG CONG", "TONG", "TOTAL", "NGAY", "HOA TIEU", "GHI CHU",
    }
    if key in bad_exact:
        return False
    if key.startswith(("TONG CONG", "NGAY ", "DANH SACH ", "KE HOACH ", "STT ")):
        return False
    return True


def classify_flag(raw_flag: str, raw_mmsi: str = "") -> Optional[Dict[str, str]]:
    mmsi_digits = re.sub(r"\D", "", str(raw_mmsi or ""))
    raw_norm = clean_ws(re.sub(r"[^a-z0-9\s]", " ", strip_accent(str(raw_flag or ""))))

    if raw_norm:
        if raw_norm in COUNTRY_CODE_MAP:
            code = COUNTRY_CODE_MAP[raw_norm]
            return {"flag": "vn" if code == "VN" else "foreign", "country": code}

        if "viet nam" in raw_norm or "vietnam" in raw_norm or re.search(r"\bvnm?\b", raw_norm):
            return {"flag": "vn", "country": "VN"}

        if re.search(r"\b(?:foreign|ngoai|nuoc ngoai|quoc te|intl|international)\b", raw_norm):
            return {"flag": "foreign", "country": ""}

        for k in sorted(COUNTRY_CODE_MAP.keys(), key=len, reverse=True):
            if len(k) >= 4 and re.search(r"(?:^|\s)" + re.escape(k) + r"(?:$|\s)", raw_norm):
                code = COUNTRY_CODE_MAP[k]
                return {"flag": "vn" if code == "VN" else "foreign", "country": code}

        if re.fullmatch(r"[a-z]{2,3}", raw_norm):
            if raw_norm not in {"na", "no", "co", "tau", "n", "x", "stt", "kg", "mt", "m3"}:
                code = COUNTRY_CODE_MAP.get(raw_norm, raw_norm.upper())
                return {"flag": "vn" if code == "VN" else "foreign", "country": code}

        if len(raw_norm) >= 4 and not re.search(r"\d", raw_norm):
            return {"flag": "foreign", "country": raw_norm.upper()[:12]}

    if len(mmsi_digits) == 9:
        if mmsi_digits.startswith("574"):
            return {"flag": "vn", "country": "VN"}
        return {"flag": "foreign", "country": f"MMSI:{mmsi_digits[:3]}"}

    return None


class _RawCell:
    __slots__ = ("texts", "img_hints", "colspan", "rowspan")

    def __init__(self, colspan: int = 1, rowspan: int = 1):
        self.texts: List[str] = []
        self.img_hints: List[str] = []
        self.colspan = colspan
        self.rowspan = rowspan

    def to_pair(self) -> Tuple[str, str]:
        txt = clean_ws(" ".join(self.texts))
        flag_hint = txt
        if (not flag_hint or len(flag_hint) <= 1) and self.img_hints:
            flag_hint = self.img_hints[0]
        return txt, flag_hint


class _TableExtractor(HTMLParser):
    """Đọc mọi thẻ <table> lồng nhau bằng stdlib, xử lý colspan/rowspan & <img> cờ."""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.tables: List[List[List[_RawCell]]] = []
        self._table_stack: List[List[List[_RawCell]]] = []
        self._row_stack: List[Optional[List[_RawCell]]] = []
        self._cell_stack: List[Optional[_RawCell]] = []
        self._skip_depth = 0
        self.title_parts: List[str] = []
        self._in_title = False

    def _safe_int(self, val: Optional[str]) -> int:
        try:
            return max(1, min(30, int(val or 1)))
        except (TypeError, ValueError):
            return 1

    def _close_cell_top(self):
        if self._cell_stack and self._cell_stack[-1] is not None:
            cell = self._cell_stack[-1]
            self._cell_stack[-1] = None
            if self._row_stack and self._row_stack[-1] is not None:
                self._row_stack[-1].append(cell)

    def _close_row_top(self):
        self._close_cell_top()
        if self._row_stack and self._row_stack[-1] is not None:
            row = self._row_stack[-1]
            self._row_stack[-1] = None
            if row and self._table_stack:
                self._table_stack[-1].append(row)

    def handle_starttag(self, tag: str, attrs):
        t = tag.lower()
        attr_map = {k.lower(): (v or "") for k, v in attrs}
        if t in ("script", "style", "noscript"):
            self._skip_depth += 1
            return
        if t == "title":
            self._in_title = True
            return
        if self._skip_depth:
            return
        if t == "table":
            self._table_stack.append([])
            self._row_stack.append(None)
            self._cell_stack.append(None)
        elif t == "tr" and self._table_stack:
            self._close_row_top()
            self._row_stack[-1] = []
        elif t in ("td", "th") and self._table_stack:
            if self._row_stack[-1] is None:
                self._row_stack[-1] = []
            self._close_cell_top()
            cs = self._safe_int(attr_map.get("colspan"))
            rs = self._safe_int(attr_map.get("rowspan"))
            self._cell_stack[-1] = _RawCell(colspan=cs, rowspan=rs)
        elif t == "br" and self._cell_stack and self._cell_stack[-1] is not None:
            self._cell_stack[-1].texts.append(" ")
        elif t == "img" and self._cell_stack and self._cell_stack[-1] is not None:
            cand = clean_ws(attr_map.get("alt") or attr_map.get("title") or "")
            if not cand:
                src_base = os.path.basename(attr_map.get("src") or "").split("?")[0]
                stem = re.sub(r"\.(?:png|jpe?g|gif|svg|webp)$", "", src_base, flags=re.I)
                stem = re.sub(r"^(?:flag[_\-]?|icon[_\-]?)", "", stem, flags=re.I)
                if 2 <= len(stem) <= 12:
                    cand = stem
            if cand:
                self._cell_stack[-1].img_hints.append(cand)

    def handle_endtag(self, tag: str):
        t = tag.lower()
        if t in ("script", "style", "noscript"):
            if self._skip_depth > 0:
                self._skip_depth -= 1
            return
        if t == "title":
            self._in_title = False
            return
        if self._skip_depth:
            return
        if t in ("td", "th") and self._cell_stack:
            self._close_cell_top()
        elif t == "tr" and self._row_stack:
            self._close_row_top()
        elif t == "table" and self._table_stack:
            self._close_row_top()
            rows = self._table_stack.pop()
            self._row_stack.pop()
            self._cell_stack.pop()
            if rows:
                self.tables.append(rows)

    def handle_data(self, data: str):
        if self._in_title:
            self.title_parts.append(data)
        if self._skip_depth or not self._cell_stack:
            return
        cell = self._cell_stack[-1]
        if cell is not None:
            cell.texts.append(data)


def expand_table_rows(raw_rows: List[List[_RawCell]]) -> List[List[Tuple[str, str]]]:
    rows_out: List[List[Tuple[str, str]]] = []
    span_grid: Dict[Tuple[int, int], Tuple[str, str]] = {}

    for r_idx, cells in enumerate(raw_rows):
        row: List[Tuple[str, str]] = []
        c_idx = 0
        for cell in cells:
            while (r_idx, c_idx) in span_grid:
                row.append(span_grid.pop((r_idx, c_idx)))
                c_idx += 1
            val = cell.to_pair()
            for dc in range(cell.colspan):
                row.append(val)
                for dr in range(1, cell.rowspan):
                    span_grid[(r_idx + dr, c_idx + dc)] = val
            c_idx += cell.colspan
        while (r_idx, c_idx) in span_grid:
            row.append(span_grid.pop((r_idx, c_idx)))
            c_idx += 1
        rows_out.append(row)
    return rows_out


def find_header_columns(row_texts: List[str]) -> Optional[Tuple[int, Dict[str, int]]]:
    name_idx = None
    name_score = 0
    flag_idx = None
    flag_score = 0
    imo_idx = None
    mmsi_idx = None

    for idx, raw in enumerate(row_texts):
        h = clean_ws(re.sub(r"[^a-z0-9\s/]", " ", strip_accent(raw)))
        if not h or len(h) > 40:
            continue
        if re.search(r"\b(?:loai|cang|ben|hoa tieu|dai ly|hang|chu|vi tri|hanh trinh|thong tin|lich tau|ke hoach)\b", h):
            continue

        ns = 0
        if re.fullmatch(r"(?:ten tau|vessel name|ship name|name of vessel|ten phuong tien)", h):
            ns = 10
        elif re.search(r"\b(?:ten tau|vessel name|ship name|name of vessel|ten phuong tien)\b", h):
            ns = 8
        elif re.fullmatch(r"(?:tau|vessel|ship|name)", h):
            ns = 6
        elif re.search(r"\b(?:tau|vessel|ship)\b", h) and len(h.split()) <= 3:
            ns = 3
        if ns > name_score:
            name_score = ns
            name_idx = idx

        fs = 0
        if re.fullmatch(r"(?:quoc tich|co tau|nationality|flag|flag state|quoc gia|country)", h):
            fs = 10
        elif re.search(r"\b(?:quoc tich|co tau|nationality|flag state|quoc gia|country|flag)\b", h):
            fs = 7
        if fs > flag_score:
            flag_score = fs
            flag_idx = idx

        if imo_idx is None and re.search(r"\bimo\b", h):
            imo_idx = idx
        if mmsi_idx is None and re.search(r"\bmmsi\b", h):
            mmsi_idx = idx

    if name_idx is not None and (flag_idx is not None or mmsi_idx is not None):
        total_score = name_score + flag_score + (2 if imo_idx is not None else 0) + (2 if mmsi_idx is not None else 0)
        return total_score, {
            "name": name_idx,
            "flag": flag_idx if flag_idx is not None else -1,
            "imo": imo_idx if imo_idx is not None else -1,
            "mmsi": mmsi_idx if mmsi_idx is not None else -1,
        }
    return None


def parse_html_tables(html: str) -> Tuple[List[Dict[str, str]], Dict[str, object]]:
    parser = _TableExtractor()
    parser.feed(html)
    parser.close()

    entries: List[Dict[str, str]] = []
    matched_tables = 0

    for raw_rows in parser.tables:
        grid = expand_table_rows(raw_rows)
        if len(grid) < 2:
            continue

        cols = None
        hdr_row_idx = -1
        best_hdr_score = -1
        for r_idx in range(min(5, len(grid))):
            row_vals = [c[0] for c in grid[r_idx]]
            found = find_header_columns(row_vals)
            if found:
                sc, col_map = found
                if r_idx < len(raw_rows) and len(raw_rows[r_idx]) < len(row_vals):
                    sc -= 2
                if sc > best_hdr_score:
                    best_hdr_score = sc
                    cols = col_map
                    hdr_row_idx = r_idx

        if not cols:
            continue

        matched_tables += 1
        for r_idx in range(hdr_row_idx + 1, len(grid)):
            row = grid[r_idx]
            if cols["name"] >= len(row):
                continue

            raw_name = row[cols["name"]][0]
            inline_imo = ""
            m_imo = re.search(r"\bimo\s*[:#\-]?\s*(\d{7})\b", raw_name, flags=re.I)
            if m_imo:
                inline_imo = m_imo.group(1)

            raw_flag = ""
            if 0 <= cols["flag"] < len(row):
                raw_flag = row[cols["flag"]][1] or row[cols["flag"]][0]

            raw_imo = inline_imo
            if 0 <= cols["imo"] < len(row):
                cand_imo = re.sub(r"\D", "", row[cols["imo"]][0])
                if len(cand_imo) == 7:
                    raw_imo = cand_imo

            raw_mmsi = ""
            if 0 <= cols["mmsi"] < len(row):
                raw_mmsi = row[cols["mmsi"]][0]

            if not raw_flag:
                m_paren = re.search(r"\(([A-Za-zÀ-ỹ\s]{2,20})\)\s*$", raw_name)
                if m_paren:
                    raw_flag = m_paren.group(1)

            ship_key = normalize_ship_key(raw_name)
            if not is_valid_ship_name(ship_key):
                continue

            cls = classify_flag(raw_flag, raw_mmsi)
            if not cls:
                continue

            entries.append({
                "key": ship_key,
                "flag": cls["flag"],
                "country": cls["country"],
                "imo": raw_imo if len(raw_imo) == 7 else "",
            })

    stats: Dict[str, object] = {
        "title": clean_ws("".join(parser.title_parts))[:80],
        "tables_total": len(parser.tables),
        "tables_matched": matched_tables,
        "rows_parsed": len(entries),
    }
    return entries, stats


def fetch_url(url: str) -> str:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8",
            "Accept-Language": "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=REQUEST_TIMEOUT) as resp:
            raw = resp.read()
            charset = resp.headers.get_content_charset() or "utf-8"
            return raw.decode(charset, errors="replace")
    except urllib.error.URLError as exc:
        if isinstance(exc.reason, ssl.SSLError):
            print(f"[WARN] TLS verify lỗi cho {url}: {exc.reason}. Thử lại verify=False (chỉ đọc trang công khai).")
            ctx = ssl._create_unverified_context()
            with urllib.request.urlopen(req, timeout=REQUEST_TIMEOUT, context=ctx) as resp:
                raw = resp.read()
                charset = resp.headers.get_content_charset() or "utf-8"
                return raw.decode(charset, errors="replace")
        raise


def load_existing(path: Path) -> Dict:
    if path.exists():
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                return data
        except Exception as exc:
            print(f"[WARN] Không đọc được {path} hiện tại ({exc}), khởi tạo mới.")
    return {
        "version": "1.0",
        "updated_at": "",
        "notes": (
            "Danh bạ quốc tịch tàu đồng bộ tự động từ Cảng vụ Hàng hải TP.HCM "
            "(vn = Tàu Việt Nam, foreign = Tàu nước ngoài). Thêm \"manual\": true để khóa chỉnh sửa thủ công."
        ),
        "vn_prefixes": list(DEFAULT_VN_PREFIXES),
        "imos": {},
        "ships": {},
    }


def merge_entries(existing: Dict, entries: List[Dict[str, str]]) -> Tuple[Dict, int, int]:
    ships_out = dict(existing.get("ships") or {})
    imos_out = dict(existing.get("imos") or {})
    added = 0
    updated = 0

    for item in entries:
        key = item["key"]
        new_rec = {"flag": item["flag"], "country": item["country"]}

        prev = ships_out.get(key)
        if prev is None:
            ships_out[key] = new_rec
            added += 1
        elif isinstance(prev, dict) and not prev.get("manual"):
            prev_flag = prev.get("flag")
            prev_country = prev.get("country") or ""
            if prev_flag != new_rec["flag"] or (not prev_country and new_rec["country"]):
                ships_out[key] = {
                    "flag": new_rec["flag"],
                    "country": new_rec["country"] or prev_country,
                }
                updated += 1

        imo = item.get("imo") or ""
        if len(imo) == 7:
            prev_i = imos_out.get(imo)
            if prev_i is None:
                imos_out[imo] = dict(new_rec)
                if prev is not None:
                    added += 1
            elif isinstance(prev_i, dict) and not prev_i.get("manual"):
                if prev_i.get("flag") != new_rec["flag"] or (not prev_i.get("country") and new_rec["country"]):
                    imos_out[imo] = {
                        "flag": new_rec["flag"],
                        "country": new_rec["country"] or (prev_i.get("country") or ""),
                    }
                    updated += 1

    merged = {
        "version": str(existing.get("version") or "1.0"),
        "updated_at": existing.get("updated_at") or "",
        "notes": existing.get("notes") or (
            "Danh bạ quốc tịch tàu đồng bộ tự động từ Cảng vụ Hàng hải TP.HCM "
            "(vn = Tàu Việt Nam, foreign = Tàu nước ngoài). Thêm \"manual\": true để khóa chỉnh sửa thủ công."
        ),
        "vn_prefixes": existing.get("vn_prefixes") or list(DEFAULT_VN_PREFIXES),
        "imos": {k: imos_out[k] for k in sorted(imos_out.keys())},
        "ships": {k: ships_out[k] for k in sorted(ships_out.keys())},
    }
    return merged, added, updated


def parse_json_payload(raw_text: str) -> List[Dict[str, str]]:
    data = json.loads(raw_text)
    entries: List[Dict[str, str]] = []

    def ingest_list(items):
        if not isinstance(items, list):
            return
        for it in items:
            if not isinstance(it, dict):
                continue
            nm = it.get("name") or it.get("shipName") or it.get("ship_name") or it.get("vessel") or it.get("ten_tau") or ""
            fl = (
                it.get("flag") or it.get("flagType") or it.get("quoc_tich")
                or it.get("quocTich") or it.get("nationality") or it.get("country")
                or (it.get("spec") or {}).get("flag")
                or (it.get("details") or {}).get("flag")
                or ""
            )
            imo = str(it.get("imo") or it.get("IMO") or (it.get("spec") or {}).get("imo") or "")
            mmsi = str(it.get("mmsi") or it.get("MMSI") or (it.get("spec") or {}).get("mmsi") or "")
            key = normalize_ship_key(nm)
            if not is_valid_ship_name(key):
                continue
            cls = classify_flag(str(fl), mmsi)
            if not cls:
                continue
            imo_digits = re.sub(r"\D", "", imo)
            entries.append({
                "key": key,
                "flag": cls["flag"],
                "country": cls["country"],
                "imo": imo_digits if len(imo_digits) == 7 else "",
            })

    if isinstance(data, list):
        ingest_list(data)
    elif isinstance(data, dict):
        for k in ("ships", "vessels", "data", "arrivals", "departures", "movements"):
            val = data.get(k)
            if isinstance(val, list):
                ingest_list(val)
            elif k == "ships" and isinstance(val, dict):
                for sk, sv in val.items():
                    key = normalize_ship_key(sk)
                    if not is_valid_ship_name(key):
                        continue
                    fl = sv if isinstance(sv, str) else (sv.get("flag") or sv.get("country") or "")
                    cls = classify_flag(str(fl), "")
                    if cls:
                        entries.append({"key": key, "flag": cls["flag"], "country": cls["country"], "imo": ""})
    return entries


def main() -> int:
    existing = load_existing(OUTPUT_PATH)
    all_entries: List[Dict[str, str]] = []
    any_fetch_ok = False

    for url in SOURCE_URLS:
        print(f"[INFO] Đang tải: {url}")
        try:
            body = fetch_url(url)
            any_fetch_ok = True
        except Exception as exc:
            print(f"[WARN] Không tải được {url}: {exc}")
            continue

        stripped = body.lstrip()
        if stripped.startswith(("{", "[")):
            try:
                parsed = parse_json_payload(body)
                print(f"[INFO] Đọc JSON xong: {len(parsed)} dòng hợp lệ.")
                all_entries.extend(parsed)
                continue
            except Exception as exc:
                print(f"[WARN] Dữ liệu giống JSON nhưng parse lỗi: {exc}")

        parsed, stats = parse_html_tables(body)
        print(
            f"[INFO] Trang '{stats['title']}' | Bảng: {stats['tables_total']} tổng, "
            f"{stats['tables_matched']} khớp tiêu đề Tên tàu/Quốc tịch, "
            f"{stats['rows_parsed']} dòng tàu đọc được."
        )
        all_entries.extend(parsed)

    if not any_fetch_ok:
        print("[WARN] Nguồn lỗi mạng/chặn IP. Giữ nguyên ship_flags.json cũ.")
        return 0

    if not all_entries:
        print("[WARN] Không khớp dòng tàu/quốc tịch nào (trang có thể tải bằng JS hoặc đổi tên cột). Giữ nguyên ship_flags.json cũ.")
        return 0

    merged, added, updated = merge_entries(existing, all_entries)
    if added == 0 and updated == 0 and OUTPUT_PATH.exists():
        print(f"[INFO] Không có tàu mới hoặc thay đổi cờ. Tổng đang lưu: {len(merged['ships'])} tàu, {len(merged['imos'])} IMO.")
        return 0

    vn_today = (dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=7)).strftime("%Y-%m-%d")
    merged["updated_at"] = vn_today
    OUTPUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT_PATH.write_text(
        json.dumps(merged, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(
        f"[OK] Đã ghi {OUTPUT_PATH}: +{added} mới, ~{updated} cập nhật | "
        f"Tổng {len(merged['ships'])} tàu, {len(merged['imos'])} IMO ({vn_today})."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
