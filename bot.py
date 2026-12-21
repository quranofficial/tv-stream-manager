import asyncio
import hashlib
import datetime
import secrets
import urllib.parse
import urllib.request
import aiohttp
import json
import logging
import os
import re
from pathlib import Path

from aiohttp import web
from telegram import InlineKeyboardButton, InlineKeyboardMarkup, ReplyKeyboardMarkup, Update
from telegram.ext import (
    Application, CallbackQueryHandler, CommandHandler, ContextTypes,
    MessageHandler, filters,
)

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
log = logging.getLogger("tv-stream-manager")

DATA = json.loads(Path("channels.json").read_text(encoding="utf-8"))
CHANNELS = DATA.get("data", [])
CHANNEL_BY_ID = {str(c["id"]): c for c in CHANNELS}
PAGE_SIZE = 10
SUPABASE_URL = (os.getenv("SUPABASE_URL") or "https://herrkhvvfmbczbcebrci.supabase.co").rstrip("/")
SUPABASE_SERVICE_ROLE_KEY = os.getenv("SUPABASE_SERVICE_ROLE_KEY", "")
TV_ADMIN_IDS = {
    item.strip() for item in os.getenv("TV_ADMIN_IDS", "").split(",")
    if item.strip().isdigit()
}

BASE = os.getenv("STREAM_BASE", "http://edge01.cdn.omxx.net/live/ku/ku/unit")
PUBLIC_BASE = os.getenv("STREAM_PUBLIC_BASE", "").rstrip("/")
ACCESS_KEY = os.getenv("STREAM_ACCESS_KEY", "")
OVERRIDES = (
    json.loads(Path("stream_keys.json").read_text(encoding="utf-8"))
    if Path("stream_keys.json").exists() else {}
)
STREAM_MODES = (
    json.loads(Path("stream_modes.json").read_text(encoding="utf-8"))
    if Path("stream_modes.json").exists() else {}
)

# Exact user-provided stream sources, kept in this existing bot module.
# Separate video/audio tracks are muxed by FFmpeg for both Telegram bot and Android app.
EXPLICIT_SOURCES = {
    "6": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/unit/pesmerge_hd/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/unit/pesmerge_hd/tracks-a1/index.fmp4.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/pesmerge_hd/tracks-a1/index.fmp4.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/pesmerge_hd/tracks-a1/mono.ts.m3u8"
        ]
    },
    "12": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/mtv/mtv_music/tracks-v1a1/mono.ts.m3u8"
    },
    "14": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/mtv/mtv_family/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/mtv/mtv_family/tracks-a1/index.fmp4.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/mtv/mtv_family/tracks-a1/index.fmp4.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/mtv/mtv_family/tracks-a1/mono.ts.m3u8"
        ]
    },
    "27": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/unit/kidco_hd/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/unit/kidco_hd/tracks-a1/index.fmp4.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/kidco_hd/tracks-a1/index.fmp4.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/kidco_hd/tracks-a1/mono.ts.m3u8"
        ]
    },
    "37": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/fox/fox_tv/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/fox/fox_tv/tracks-a1/index.fmp4.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/fox/fox_tv/tracks-a1/index.fmp4.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/fox/fox_tv/tracks-a1/mono.ts.m3u8"
        ]
    },
    "43": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/dunya_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "49": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/befrin_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "66": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/speda_sound2/tracks-v1a1/mono.ts.m3u8"
    },
    "67": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/unit/shams_4k/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/unit/shams_4k/tracks-a1/mono.ts.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/shams_4k/tracks-a1/mono.ts.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/shams_4k/tracks-a1/index.fmp4.m3u8"
        ]
    },
    "81": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/mtv/mtv_sport/tracks-v1a1/mono.ts.m3u8"
    },
    "133": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/bnar_action_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "134": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/bnar_movies_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "135": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/bnar_family_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "160": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/speda_4k/tracks-v1a1/mono.ts.m3u8"
    },
    "163": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/sahar_4k/tracks-v1a1/mono.ts.m3u8"
    },
    "166": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/rojava_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "167": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/payam_4k/tracks-v1a1/mono.ts.m3u8"
    },
    "169": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/kirkuk/tracks-v1a1/mono.ts.m3u8"
    },
    "170": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/jin_hd/tracks-v1a1/mono.ts.m3u8"
    },
    "171": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/iraqia_kurdi/tracks-v1a1/mono.ts.m3u8"
    },
    "173": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/bangawaz/tracks-v1a1/mono.ts.m3u8"
    },
    "174": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/unit/amozhgary_tv_hd/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/unit/amozhgary_tv_hd/tracks-a1/index.fmp4.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/amozhgary_tv_hd/tracks-a1/index.fmp4.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/amozhgary_tv_hd/tracks-a1/mono.ts.m3u8"
        ]
    },
    "184": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/trt/trt_kurdi_4k/tracks-v1a1/mono.ts.m3u8"
    },
    "193": {
        "mode": "muxed",
        "url": "http://edge01.cdn.omxx.net/live/ku/ku/unit/kurdsat_news_4k/tracks-v1a1/mono.ts.m3u8"
    },
    "5391": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/ku/ku/unit/gk_plus/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/ku/ku/unit/gk_plus/tracks-a1/index.fmp4.m3u8",
        "audio_options": [
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/gk_plus/tracks-a1/index.fmp4.m3u8",
            "http://edge01.cdn.omxx.net/live/ku/ku/unit/gk_plus/tracks-a1/mono.ts.m3u8"
        ]
    },
    "2634": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_hd/tracks-v1a1/mono.ts.m3u8"},
    "2635": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_1_hd/tracks-v1a1/mono.ts.m3u8"},
    "2636": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_2_hd/tracks-v1a1/mono.ts.m3u8"},
    "2637": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_3_hd/tracks-v1a1/mono.ts.m3u8"},
    "2638": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_4_hd/tracks-v1a1/mono.ts.m3u8"},
    "2639": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_5_hd/tracks-v1a1/mono.ts.m3u8"},
    "2640": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_6_hd/tracks-v1a1/mono.ts.m3u8"},
    "2641": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_7_hd/tracks-v1a1/mono.ts.m3u8"},
    "2642": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_8_hd/tracks-v1a1/mono.ts.m3u8"},
    "2643": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_9_hd/tracks-v1a1/mono.ts.m3u8"},
    "2644": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_1_hd/tracks-v1a1/mono.ts.m3u8"},
    "2645": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_2_hd/tracks-v1a1/mono.ts.m3u8"},
    "2646": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_3_hd/tracks-v1a1/mono.ts.m3u8"},
    "2647": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_4_hd/tracks-v1a1/mono.ts.m3u8"},
    "2648": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_5_hd/tracks-v1a1/mono.ts.m3u8"},
    "2649": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_6_hd/tracks-v1a1/mono.ts.m3u8"},
    "2650": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_7_hd/tracks-v1a1/mono.ts.m3u8"},
    "2651": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_8_hd/tracks-v1a1/mono.ts.m3u8"},
    "2652": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_xtra_9_hd/tracks-v1a1/mono.ts.m3u8"},
    "2675": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_1/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_1/tracks-a1/index.fmp4.m3u8",
        "audio_options": ["http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_1/tracks-a1/index.fmp4.m3u8"]
    },
    "2676": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_2/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_2/tracks-a1/index.fmp4.m3u8",
        "audio_options": ["http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_2/tracks-a1/index.fmp4.m3u8"]
    },
    "2677": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_3/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_3/tracks-a1/index.fmp4.m3u8",
        "audio_options": ["http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_3/tracks-a1/index.fmp4.m3u8"]
    },
    "2678": {
        "mode": "separate",
        "video": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_4/tracks-v1/index.fmp4.m3u8",
        "audio": "http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_4/tracks-a1/index.fmp4.m3u8",
        "audio_options": ["http://edge01.cdn.omxx.net/live/tr/tr/unit/beIN_Sports_4/tracks-a1/index.fmp4.m3u8"]
    },
    "4352": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sports_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5481": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_1_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5482": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_2_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5483": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_3_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5484": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_4_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5485": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_5_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5486": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_6_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5487": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_7_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5488": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_8_fhd/tracks-v1a1/mono.ts.m3u8"},
    "5489": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sport_9_fhd/tracks-v1a1/mono.ts.m3u8"},
    "4353": {"mode": "muxed", "url": "http://edge01.cdn.omxx.net/live/ar/qa/bein/bein_sports_news/tracks-v1a1/mono.ts.m3u8"}
}


def slug_for(channel):
    cid = str(channel["id"])
    if cid in OVERRIDES:
        return OVERRIDES[cid]
    name = channel["name"].strip()
    lower_words = re.sub(r"[^a-z0-9]+", " ", name.lower()).strip()
    preserve_words = re.sub(r"[^A-Za-z0-9]+", " ", name).strip()
    candidates = (
        lower_words.replace(" ", "_"),
        lower_words.replace(" ", ""),
        lower_words.replace(" ", "-"),
        preserve_words.replace(" ", "_"),
        preserve_words.replace(" ", ""),
        preserve_words.replace(" ", "-"),
    )
    return next((x for x in candidates if x), "")


SLUG_CACHE = {}
CHANNEL_STATS_CACHE = None
CHANNEL_STATS_CACHE_AT = 0.0


async def _manifest_ok(session, url):
    try:
        timeout = aiohttp.ClientTimeout(total=10)
        async with session.get(url, timeout=timeout) as response:
            if response.status != 200:
                return False, response.status
            body = await response.content.read(4096)
            return b"#EXTM3U" in body, response.status
    except (aiohttp.ClientError, asyncio.TimeoutError) as exc:
        return False, type(exc).__name__


async def _ffmpeg_smoke_test(video_url, audio_url, cid, name, slug, muxed=False):
    common = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-rw_timeout", "20000000",
              "-allowed_extensions", "ALL", "-extension_picky", "0", "-i"]
    if muxed:
        cmd = common + [video_url, "-map", "0:v:0", "-map", "0:a:0",
                        "-t", "4", "-c", "copy", "-f", "mpegts", "pipe:1"]
    else:
        cmd = common + [video_url, "-rw_timeout", "20000000",
                        "-allowed_extensions", "ALL", "-extension_picky", "0", "-i", audio_url,
                        "-map", "0:v:0", "-map", "1:a:0",
                        "-t", "4", "-c", "copy", "-f", "mpegts", "pipe:1"]
    try:
        proc = await asyncio.create_subprocess_exec(
            *cmd, stdout=asyncio.subprocess.DEVNULL, stderr=asyncio.subprocess.PIPE
        )
        _, stderr = await asyncio.wait_for(proc.communicate(), timeout=35)
        if proc.returncode == 0:
            log.info("FFmpeg test passed: channel=%s name=%s slug=%s mode=%s",
                     cid, name, slug, "muxed" if muxed else "separate")
            return True
        log.warning("FFmpeg test failed: channel=%s slug=%s mode=%s error=%s",
                    cid, slug, "muxed" if muxed else "separate",
                    stderr.decode("utf-8", errors="replace").strip()[-1000:])
        return False
    except (asyncio.TimeoutError, FileNotFoundError, OSError) as exc:
        log.warning("FFmpeg test error for channel %s slug=%s: %s", cid, slug, exc)
        if 'proc' in locals() and proc.returncode is None:
            proc.kill()
            await proc.wait()
        return False


def source_candidates(channel):
    """Yield channel-specific slugs; every track URL is derived from the same slug."""
    cid = str(channel["id"])
    known = {
        "197": ["ava_4k"], "198": ["rudaw_4k"],
        "195": ["k24_4k"], "194": ["kurdsat_4k"],
        "183": ["channel_8_4k"], "192": ["nrt"],
        "191": ["nrt_2_hd"], "190": ["nrt_3_kids_hd"],
        "182": ["waar_4k"], "185": ["zagros_4k"],
        "180": ["kurdmax_sound2", "kurdmax"],
        "179": ["kurdmax", "kurdmax_sound2"],
        "178": ["kurdmax_show_sound2", "kurdmax_show"],
        "177": ["kurdmax_show", "kurdmax_show_sound2"],
    }
    name = channel["name"].strip()
    lower_words = re.sub(r"[^a-z0-9]+", " ", name.lower()).strip()
    preserve_words = re.sub(r"[^A-Za-z0-9]+", " ", name).strip()
    generated = [
        lower_words.replace(" ", "_"), lower_words.replace(" ", ""),
        lower_words.replace(" ", "-"), preserve_words.replace(" ", "_"),
        preserve_words.replace(" ", ""), preserve_words.replace(" ", "-"),
    ]
    override = OVERRIDES.get(cid)
    slugs = list(dict.fromkeys(
        slug for slug in ([override] if override else []) + known.get(cid, []) + generated if slug
    ))
    yield from slugs


def _split_track_urls(muxed_url):
    """Derive v1 and a1 only by changing the track path of this exact source URL."""
    parts = urllib.parse.urlsplit(muxed_url)
    marker = "/tracks-v1a1/"
    if marker not in parts.path:
        return None
    base_path = parts.path.split(marker, 1)[0].rstrip("/")
    video_path = base_path + "/tracks-v1/index.fmp4.m3u8"
    audio_paths = [
        base_path + "/tracks-a1/index.fmp4.m3u8",
        base_path + "/tracks-a1/mono.ts.m3u8",
    ]
    video_url = urllib.parse.urlunsplit(parts._replace(path=video_path))
    audio_urls = [urllib.parse.urlunsplit(parts._replace(path=p)) for p in audio_paths]
    return video_url, audio_urls


async def _test_separate_source(session, video_url, audio_urls, cid, name, slug):
    vok, vs = await _manifest_ok(session, video_url)
    if not vok:
        log.info("Separate source has no video: channel=%s slug=%s status=%s", cid, slug, vs)
        return None
    for audio_url in audio_urls:
        aok, ast = await _manifest_ok(session, audio_url)
        log.info("Separate track probe channel=%s slug=%s video=%s audio=%s",
                 cid, slug, vs, ast)
        if aok and await _ffmpeg_smoke_test(video_url, audio_url, cid, name, slug):
            return {"mode": "separate", "video": video_url,
                    "audio": audio_url, "slug": slug}
    return None


async def _play_url_candidates(session, channel):
    """
    Ask the channel catalog for its current playable URL. The catalog endpoint
    may redirect to HLS or return a JSON document containing a signed URL.
    No credentials are assumed; an optional token can be supplied by the
    operator without changing the existing deployment configuration.
    """
    endpoint = str(channel.get("play_url") or "").strip()
    if not endpoint.startswith(("http://", "https://")):
        return []
    headers = {"Accept": "application/json, application/vnd.apple.mpegurl, */*"}
    token = os.getenv("STACKGRID_API_TOKEN", "").strip()
    if token:
        headers["Authorization"] = "Bearer " + token
    try:
        timeout = aiohttp.ClientTimeout(total=18, connect=8)
        async with session.get(endpoint, headers=headers, timeout=timeout,
                               allow_redirects=True) as response:
            body = await response.content.read(256 * 1024)
            if response.status != 200:
                log.info("Catalog play_url unavailable: channel=%s status=%s",
                         channel.get("id"), response.status)
                return []
            text = body.decode("utf-8", errors="replace").strip()
            candidates = []
            if text.startswith("#EXTM3U") or "mpegurl" in response.headers.get("Content-Type", "").lower():
                candidates.append(str(response.url))
            else:
                try:
                    payload = json.loads(text)
                except (ValueError, TypeError):
                    payload = None

                url_keys = {"url", "uri", "src", "file", "play_url",
                            "stream_url", "hls_url", "manifest_url",
                            "playback_url", "source_url"}
                def collect(value, parent_key=""):
                    if isinstance(value, dict):
                        for key, child in value.items():
                            collect(child, str(key).lower())
                    elif isinstance(value, list):
                        for child in value:
                            collect(child, parent_key)
                    elif isinstance(value, str):
                        candidate = value.strip()
                        if parent_key in url_keys and candidate:
                            candidates.append(urllib.parse.urljoin(str(response.url), candidate))

                if payload is not None:
                    collect(payload)
                # Some catalog versions wrap a URL in an unlabelled string.
                for candidate in re.findall(r"https?://[^\s"'<>]+", text):
                    if ".m3u8" in candidate.lower():
                        candidates.append(candidate.rstrip("),]}"))
            clean = []
            for candidate in candidates:
                candidate = candidate.strip()
                if candidate.startswith(("http://", "https://")) and candidate != endpoint and candidate not in clean:
                    clean.append(candidate)
            return clean
    except (aiohttp.ClientError, asyncio.TimeoutError, UnicodeError) as exc:
        log.info("Catalog play_url request failed for channel %s: %s",
                 channel.get("id"), type(exc).__name__)
        return []


async def _test_catalog_source(session, channel, url):
    cid = str(channel["id"])
    name = channel["name"]
    ok, status = await _manifest_ok(session, url)
    log.info("Catalog source probe channel=%s status=%s", cid, status)
    if ok and await _ffmpeg_smoke_test(url, None, cid, name, "catalog", True):
        return {"mode": "muxed", "url": url, "slug": "catalog"}
    split = _split_track_urls(url)
    if split:
        separate = await _test_separate_source(
            session, split[0], split[1], cid, name, "catalog"
        )
        if separate:
            return separate
    return None


async def resolve_source(channel):
    cid = str(channel["id"])
    if cid in SLUG_CACHE:
        return SLUG_CACHE[cid]

    headers = {"User-Agent": "Mozilla/5.0 TVStreamManager/2.0"}
    async with aiohttp.ClientSession(headers=headers) as session:
        # User-verified exact sources always take priority.
        explicit = EXPLICIT_SOURCES.get(cid)
        if explicit:
            mode = explicit.get("mode", "muxed")
            if mode == "separate":
                exact = await _test_separate_source(
                    session, explicit["video"],
                    explicit.get("audio_options") or [explicit["audio"]],
                    cid, channel["name"], "explicit",
                )
                if exact:
                    SLUG_CACHE[cid] = exact
                    return exact
            else:
                url = explicit["url"]
                ok, status = await _manifest_ok(session, url)
                log.info("Explicit v1a1 probe channel=%s status=%s", cid, status)
                # Keep a complete v1a1 stream untouched; never add another audio track.
                if ok and await _ffmpeg_smoke_test(
                    url, None, cid, channel["name"], "explicit", True
                ):
                    result = {"mode": "muxed", "url": url, "slug": "explicit"}
                    SLUG_CACHE[cid] = result
                    return result
                # Only if the combined source fails, inspect tracks from this same URL.
                split = _split_track_urls(url)
                if split:
                    separate = await _test_separate_source(
                        session, split[0], split[1], cid, channel["name"], "explicit"
                    )
                    if separate:
                        SLUG_CACHE[cid] = separate
                        return separate
            log.warning("Explicit source failed channel=%s; trying catalog play_url and same-channel candidates", cid)

        # Resolve the catalog's current signed URL before falling back to guessed slugs.
        for catalog_url in await _play_url_candidates(session, channel):
            catalog_source = await _test_catalog_source(session, channel, catalog_url)
            if catalog_source:
                SLUG_CACHE[cid] = catalog_source
                return catalog_source


        # The channel catalog is the authoritative source of signed/current
        # playback URLs. Use it before guessing CDN slugs from display names.
        for catalog_url in await _play_url_candidates(session, channel):
            catalog_source = await _test_catalog_source(session, channel, catalog_url)
            if catalog_source:
                SLUG_CACHE[cid] = catalog_source
                return catalog_source

        for slug in source_candidates(channel):
            muxed_url = f"{BASE.rstrip('/')}/{slug}/tracks-v1a1/mono.ts.m3u8"
            ok, status = await _manifest_ok(session, muxed_url)
            log.info("Source probe channel=%s slug=%s v1a1=%s", cid, slug, status)
            # v1a1 is preferred and returned as-is when FFmpeg confirms both streams.
            if ok and await _ffmpeg_smoke_test(
                muxed_url, None, cid, channel["name"], slug, True
            ):
                result = {"mode": "muxed", "url": muxed_url, "slug": slug}
                SLUG_CACHE[cid] = result
                return result

            # No complete muxed stream: test v1 and a1 derived from this same slug.
            split = _split_track_urls(muxed_url)
            if split:
                separate = await _test_separate_source(
                    session, split[0], split[1], cid, channel["name"], slug
                )
                if separate:
                    SLUG_CACHE[cid] = separate
                    return separate

    log.error("No working v1a1 or same-channel v1+a1 source found for channel %s (%s)",
              cid, channel["name"])
    return None

async def resolve_slug(channel):
    source = await resolve_source(channel)
    return source["slug"] if source else None


def channel_page(page=0, query=""):
    items = CHANNELS
    if query:
        q = query.casefold()
        items = [
            c for c in items
            if q in c["name"].casefold()
            or q in str(c.get("genre", "")).casefold()
        ]
    start = page * PAGE_SIZE
    part = items[start:start + PAGE_SIZE]
    rows = [[InlineKeyboardButton(c["name"], callback_data=f"ch:{c['id']}")] for c in part]
    nav = []
    if page > 0:
        nav.append(InlineKeyboardButton("⬅️ پێشوو", callback_data=f"page:{page-1}"))
    if start + PAGE_SIZE < len(items):
        nav.append(InlineKeyboardButton("➡️ زیاتر", callback_data=f"page:{page+1}"))
    if nav:
        rows.append(nav)
    return InlineKeyboardMarkup(rows), len(items)


async def _probe_video_codec(video_url):
    """Return the input video codec; None means detection was unavailable."""
    cmd = [
        "ffprobe", "-v", "error", "-rw_timeout", "20000000",
        "-select_streams", "v:0", "-show_entries", "stream=codec_name",
        "-of", "default=noprint_wrappers=1:nokey=1", video_url,
    ]
    try:
        proc = await asyncio.create_subprocess_exec(
            *cmd, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE
        )
        stdout, stderr = await asyncio.wait_for(proc.communicate(), timeout=20)
        if proc.returncode == 0:
            codec = stdout.decode("utf-8", errors="replace").strip().lower()
            return codec or None
        log.warning("Could not detect video codec: %s",
                    stderr.decode("utf-8", errors="replace").strip()[-500:])
    except (asyncio.TimeoutError, FileNotFoundError, OSError) as exc:
        log.warning("Video codec probe failed: %s", exc)
        if 'proc' in locals() and proc.returncode is None:
            proc.kill()
            await proc.wait()
    return None


async def stream_handler(request):
    if ACCESS_KEY and request.query.get("key") != ACCESS_KEY:
        raise web.HTTPForbidden(text="Invalid stream key")
    cid = request.match_info["channel_id"]
    channel = CHANNEL_BY_ID.get(cid)
    if channel is None:
        raise web.HTTPNotFound(text="Unknown channel")

    source = await resolve_source(channel)
    if not source:
        raise web.HTTPBadGateway(
            text="No tested working source was found for this channel. Check Actions logs."
        )
    video_input = source["url"] if source["mode"] == "muxed" else source["video"]
    video_codec = await _probe_video_codec(video_input)
    # The Android app uses this User-Agent and needs broadly supported H.264/AAC.
    # VLC clients keep the original stream-copy behavior unless HEVC is detected.
    android_client = "TVStreamManager" in request.headers.get("User-Agent", "")
    transcode_video = android_client or video_codec in {"hevc", "h265"} or cid in {"195", "196", "198"}
    transcode_audio = android_client
    log.info(
        "Relay codecs: channel=%s input_video=%s android_client=%s video_transcode=%s audio_transcode=%s",
        cid, video_codec or "unknown", android_client, transcode_video, transcode_audio,
    )

    cmd = [
        "ffmpeg", "-hide_banner", "-loglevel", "error",
        "-rw_timeout", "20000000", "-allowed_extensions", "ALL",
        "-extension_picky", "0", "-i", video_input,
    ]
    if source["mode"] == "separate":
        cmd += [
            "-rw_timeout", "20000000", "-allowed_extensions", "ALL",
            "-extension_picky", "0", "-i", source["audio"],
            "-map", "0:v:0", "-map", "1:a:0",
        ]
    else:
        cmd += ["-map", "0:v:0", "-map", "0:a:0"]

    if transcode_video:
        # Only HEVC/H.265 is converted; all other channels remain stream-copy.
        cmd += [
            "-c:v", "libx264", "-preset", "ultrafast",
            "-tune", "zerolatency", "-crf", "23",
            "-pix_fmt", "yuv420p",
        ]
    else:
        cmd += ["-c:v", "copy"]
    if transcode_audio:
        cmd += ["-c:a", "aac", "-b:a", "128k", "-ac", "2", "-ar", "48000"]
    else:
        cmd += ["-c:a", "copy"]
    cmd += [
        "-mpegts_flags", "+resend_headers",
        "-f", "mpegts", "pipe:1",
    ]
    log.info("Starting combined relay for channel %s (%s)", cid, channel["name"])
    try:
        proc = await asyncio.create_subprocess_exec(
            *cmd, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE
        )
    except FileNotFoundError:
        raise web.HTTPServiceUnavailable(text="FFmpeg is not installed")

    try:
        first = await asyncio.wait_for(proc.stdout.read(188 * 64), timeout=45)
        if not first:
            _, err = await asyncio.wait_for(proc.communicate(), timeout=10)
            detail = err.decode("utf-8", errors="replace").strip()[-1800:]
            log.error("FFmpeg failed for channel %s (%s): %s", cid, channel["name"], detail or "no stderr output")
            raise web.HTTPBadGateway(
                text="FFmpeg could not produce the combined stream. Check GitHub Actions logs for the FFmpeg error."
            )
        response = web.StreamResponse(
            status=200,
            headers={
                "Content-Type": "video/mp2t",
                "Cache-Control": "no-store, no-cache, must-revalidate",
                "Access-Control-Allow-Origin": "*",
                "X-Content-Type-Options": "nosniff",
            },
        )
        await response.prepare(request)
        await response.write(first)
        while True:
            chunk = await proc.stdout.read(188 * 256)
            if not chunk:
                break
            await response.write(chunk)
        await response.write_eof()
        return response
    except asyncio.TimeoutError:
        raise web.HTTPGatewayTimeout(text="Timed out waiting for the stream source")
    except (ConnectionResetError, asyncio.CancelledError):
        raise
    finally:
        if proc.returncode is None:
            proc.terminate()
            try:
                await asyncio.wait_for(proc.wait(), timeout=5)
            except asyncio.TimeoutError:
                proc.kill()
                await proc.wait()


async def source_info_handler(request):
    if ACCESS_KEY and request.query.get("key") != ACCESS_KEY:
        raise web.HTTPForbidden(text="Invalid stream key")
    cid = request.match_info["channel_id"]
    channel = CHANNEL_BY_ID.get(cid)
    if channel is None:
        raise web.HTTPNotFound(text="Unknown channel")
    source = await resolve_source(channel)
    if not source:
        raise web.HTTPBadGateway(text="No tested working source was found")
    relay_url = f"{PUBLIC_BASE}/stream/{cid}.ts?key={ACCESS_KEY}"
    payload = {"channel_id": cid, "name": channel["name"], "mode": source["mode"], "relay_url": relay_url}
    if source["mode"] == "muxed":
        payload["direct_url"] = source["url"]
    else:
        payload["video_url"] = source["video"]
        payload["audio_url"] = source["audio"]
    return web.json_response(payload, headers={"Cache-Control": "no-store"})


async def health_handler(_request):
    return web.json_response({"status": "ok", "channels": len(CHANNELS)})


async def post_init(application: Application):
    server = web.Application()
    server.router.add_get("/stream/{channel_id}.ts", stream_handler)
    server.router.add_get("/source/{channel_id}", source_info_handler)
    server.router.add_get("/health", health_handler)
    runner = web.AppRunner(server)
    await runner.setup()
    site = web.TCPSite(runner, "0.0.0.0", int(os.getenv("PORT", "8080")))
    await site.start()
    application.bot_data["http_runner"] = runner
    log.info("Combined stream HTTP server started on port %s", os.getenv("PORT", "8080"))


async def post_shutdown(application: Application):
    runner = application.bot_data.get("http_runner")
    if runner:
        await runner.cleanup()



def _tv_admin_allowed(update: Update) -> bool:
    user = update.effective_user
    return bool(user and str(user.id) in TV_ADMIN_IDS)


def _tv_supabase_request(method: str, path: str, payload=None):
    if not SUPABASE_URL or not SUPABASE_SERVICE_ROLE_KEY:
        raise RuntimeError("TV login backend secrets are not configured in GitHub Actions.")
    url = SUPABASE_URL + "/rest/v1/tv_login_codes" + path
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    request = urllib.request.Request(url, data=data, method=method, headers={
        "apikey": SUPABASE_SERVICE_ROLE_KEY,
        "Authorization": "Bearer " + SUPABASE_SERVICE_ROLE_KEY,
        "Content-Type": "application/json",
        "Prefer": "return=representation",
    })
    with urllib.request.urlopen(request, timeout=15) as response:
        body = response.read().decode("utf-8")
        return json.loads(body) if body else []


async def tvadminid(update: Update, context: ContextTypes.DEFAULT_TYPE):
    user = update.effective_user
    if user:
        await update.effective_message.reply_text(
            f"Telegram ID ـەکەت: {user.id}\\n"
            "بۆ چالاککردنی فەرمانی کۆدی TV، ئەم ژمارەیە وەک GitHub Secret بە ناوی TV_ADMIN_IDS دابنێ."
        )


async def tvcode(update: Update, context: ContextTypes.DEFAULT_TYPE):
    if not _tv_admin_allowed(update):
        await update.effective_message.reply_text("⛔ ئەم فەرمانە تەنها بۆ ئەدمینی TV ـە.")
        return
    days = 30
    label = " ".join(context.args).strip()
    if context.args and context.args[0].isdigit():
        days = max(1, min(365, int(context.args[0])))
        label = " ".join(context.args[1:]).strip()
    code = "".join(secrets.choice("ABCDEFGHJKLMNPQRSTUVWXYZ23456789") for _ in range(12))
    expires = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=days)
    try:
        await asyncio.to_thread(
            _tv_supabase_request, "POST", "",
            {"code_hash": hashlib.sha256(code.encode()).hexdigest(),
             "label": label[:80] or None, "is_active": True,
             "expires_at": expires.isoformat()}
        )
    except Exception as exc:
        log.exception("Could not create TV login code")
        await update.effective_message.reply_text(f"❌ نەیتوانی کۆد دروست بکات: {exc}")
        return
    await update.effective_message.reply_text(
        "✅ کۆدی چوونەژوورەوە دروست کرا. تەنها یەکجار و لە یەک ئامێر کار دەکات.\\n\\n"
        f"🔐 کۆد: <code>{code}</code>\\n"
        f"📅 ماوە: {days} ڕۆژ\\n"
        f"⏳ بەسەرچوون: {expires.strftime('%Y-%m-%d %H:%M UTC')}\\n"
        "⚠️ ئەم کۆدە تەنها ئەمجارە پیشان دەدرێت؛ بە پارێزراوی بینێرە.",
        parse_mode="HTML"
    )


async def tvcodes(update: Update, context: ContextTypes.DEFAULT_TYPE):
    if not _tv_admin_allowed(update):
        await update.effective_message.reply_text("⛔ ئەم فەرمانە تەنها بۆ ئەدمینی TV ـە.")
        return
    query = urllib.parse.urlencode({
        "select": "id,label,created_at,expires_at,redeemed_at,revoked_at,is_active",
        "order": "created_at.desc", "limit": "30"
    })
    try:
        rows = await asyncio.to_thread(_tv_supabase_request, "GET", "?" + query)
    except Exception as exc:
        await update.effective_message.reply_text(f"❌ هەڵە لە وەرگرتنی لیست: {exc}")
        return
    if not rows:
        await update.effective_message.reply_text("هێشتا هیچ کۆدێک دروست نەکراوە.")
        return
    lines = ["📋 دوایین کۆدەکانی TV:"]
    for row in rows:
        status = "بەکارهاتوو" if row.get("redeemed_at") else ("ڕەتکراوە" if row.get("revoked_at") or not row.get("is_active") else "چاوەڕێی بەکارهێنان")
        lines.append(f"• {row.get('label') or 'بێ ناونیشان'} — {status} — ID: {row['id']}")
    await update.effective_message.reply_text("\\n".join(lines))


async def tvrevoke(update: Update, context: ContextTypes.DEFAULT_TYPE):
    if not _tv_admin_allowed(update):
        await update.effective_message.reply_text("⛔ ئەم فەرمانە تەنها بۆ ئەدمینی TV ـە.")
        return
    if not context.args or not re.fullmatch(r"[0-9a-fA-F-]{36}", context.args[0]):
        await update.effective_message.reply_text("بەکارهێنان: /tvrevoke CODE_ID")
        return
    code_id = context.args[0]
    try:
        query = urllib.parse.urlencode({"id": "eq." + code_id})
        await asyncio.to_thread(
            _tv_supabase_request, "PATCH", "?" + query,
            {"is_active": False, "revoked_at": datetime.datetime.now(datetime.timezone.utc).isoformat()}
        )
    except Exception as exc:
        await update.effective_message.reply_text(f"❌ نەیتوانی کۆدەکە هەڵبوەشێنێتەوە: {exc}")
        return
    await update.effective_message.reply_text("✅ کۆدەکە هەڵوەشێندرایەوە.")


def main_menu_keyboard(update: Update):
    rows = [
        ["📺 لیستی کەناڵەکان", "🔎 گەڕانی کەناڵ"],
        ["📊 ئاماری کەناڵەکان", "ℹ️ دۆخی بۆت"],
        ["🔄 نوێکردنەوە", "🧹 پاککردنەوە"],
        ["📜 ڕێنمایی و لاگ"],
    ]
    if _tv_admin_allowed(update):
        rows.extend([
            ["🆔 ناسنامەی ئەدمین", "🔐 دروستکردنی کۆدی TV"],
            ["📋 کۆدەکانی TV", "⛔ هەڵوەشاندنەوەی کۆدی TV"],
        ])
    return ReplyKeyboardMarkup(rows, resize_keyboard=True, is_persistent=True)


async def show_channel_list(message, context):
    markup, total = channel_page()
    await message.reply_text(
        f"📺 {total} کەناڵ بەردەستن. کەناڵێک هەڵبژێرە:",
        reply_markup=markup,
    )


async def start(update: Update, context: ContextTypes.DEFAULT_TYPE):
    context.user_data.clear()
    await update.effective_message.reply_text(
        "📺 بەخێربێیت بۆ بۆتی KURDISH TV+\n"
        "هەموو تایبەتمەندییەکانت لە دوگمەکانی خوارەوە دەست دەکەون.",
        reply_markup=main_menu_keyboard(update),
    )
    await show_channel_list(update.effective_message, context)


async def _show_search(update: Update, context: ContextTypes.DEFAULT_TYPE, query: str):
    query = query.strip()
    if not query:
        await update.effective_message.reply_text("ناوی کەناڵ یان جۆری کەناڵ بنووسە.")
        return
    markup, total = channel_page(0, query)
    if not total:
        await update.effective_message.reply_text("هیچ کەناڵێک نەدۆزرایەوە.")
    else:
        context.user_data["query"] = query
        await update.effective_message.reply_text(f"🔎 ئەنجامەکان: {total}", reply_markup=markup)


async def search(update: Update, context: ContextTypes.DEFAULT_TYPE):
    query = " ".join(context.args).strip()
    if not query:
        context.user_data["awaiting_search"] = True
        await update.effective_message.reply_text("🔎 تکایە ناوی کەناڵ یان جۆری کەناڵ بنووسە.")
        return
    await _show_search(update, context, query)


async def _send_channel_stats(message, working, failed_channels, unknown_channels, cached=False):
    failed = len(failed_channels)
    unknown = len(unknown_channels)
    heading = "📊 ئەنجامی پشکنینی کەناڵەکان"
    if cached:
        heading += " (کاشکراو، تا ٣ خولەک)"
    await message.reply_text(
        f"{heading}:\n\n"
        f"🟢 کارا: {working}\n"
        f"🔴 کار ناکەن: {failed}\n"
        f"🟡 نەتوانرا پشتڕاست بکرێنەوە: {unknown}\n"
        f"📺 کۆی گشتی: {len(CHANNELS)}"
    )

    async def send_name_list(title, channels):
        if not channels:
            return
        lines = [title]
        lines.extend(f"• {item['name']} — ID: {item['id']}" for item in channels)
        chunk = ""
        for line in lines:
            candidate = f"{chunk}\n{line}" if chunk else line
            if len(candidate) > 3500:
                await message.reply_text(chunk)
                chunk = line
            else:
                chunk = candidate
        if chunk:
            await message.reply_text(chunk)

    await send_name_list("🔴 لیستی کەناڵە ناکاراکان:", failed_channels)
    await send_name_list("🟡 لیستی کەناڵە نادیارەکان (timeout):", unknown_channels)


async def channel_stats(update: Update, context: ContextTypes.DEFAULT_TYPE):
    global CHANNEL_STATS_CACHE, CHANNEL_STATS_CACHE_AT
    now = asyncio.get_running_loop().time()
    if CHANNEL_STATS_CACHE is not None and now - CHANNEL_STATS_CACHE_AT < 180:
        working, failed_channels, unknown_channels = CHANNEL_STATS_CACHE
        await _send_channel_stats(
            update.effective_message, working, failed_channels, unknown_channels, cached=True
        )
        return

    progress = await update.effective_message.reply_text(
        f"⏳ پشکنینی {len(CHANNELS)} کەناڵ دەستپێکرد... تکایە چاوەڕێ بکە."
    )
    semaphore = asyncio.Semaphore(12)

    async def check_one(channel):
        async with semaphore:
            try:
                source = await asyncio.wait_for(resolve_source(channel), timeout=50)
                return ("working" if source else "failed", channel)
            except asyncio.TimeoutError:
                return ("unknown", channel)
            except Exception:
                log.exception("Channel status check failed: %s", channel.get("id"))
                return ("unknown", channel)

    tasks = [asyncio.create_task(check_one(channel)) for channel in CHANNELS]
    working = completed = 0
    failed_channels = []
    unknown_channels = []
    for task in asyncio.as_completed(tasks):
        result, channel = await task
        if result == "working":
            working += 1
        elif result == "failed":
            failed_channels.append({"id": channel["id"], "name": channel["name"]})
        else:
            unknown_channels.append({"id": channel["id"], "name": channel["name"]})
        completed += 1
        if completed % 30 == 0 and completed < len(CHANNELS):
            try:
                await progress.edit_text(
                    f"⏳ پشکنین بەردەوامە: {completed}/{len(CHANNELS)}\n"
                    f"🟢 کارا: {working} | 🔴 ناکارا: {len(failed_channels)} | "
                    f"🟡 نادیار: {len(unknown_channels)}"
                )
            except Exception:
                pass

    failed_channels.sort(key=lambda item: str(item["name"]).casefold())
    unknown_channels.sort(key=lambda item: str(item["name"]).casefold())
    CHANNEL_STATS_CACHE = (working, failed_channels, unknown_channels)
    CHANNEL_STATS_CACHE_AT = asyncio.get_running_loop().time()
    try:
        await progress.delete()
    except Exception:
        pass
    await _send_channel_stats(
        update.effective_message, working, failed_channels, unknown_channels
    )


async def menu_buttons(update: Update, context: ContextTypes.DEFAULT_TYPE):
    message = update.effective_message
    choice = (message.text or "").strip()

    if context.user_data.pop("awaiting_search", False):
        await _show_search(update, context, choice)
        return
    if context.user_data.pop("awaiting_revoke", False):
        if not _tv_admin_allowed(update):
            await message.reply_text("⛔ تەنها ئەدمین دەتوانێت ئەم کارە بکات.")
            return
        if not re.fullmatch(r"[0-9a-fA-F-]{36}", choice):
            await message.reply_text("ID ـی کۆد دروست نییە؛ دووبارە هەوڵ بدە.")
            context.user_data["awaiting_revoke"] = True
            return
        try:
            query = urllib.parse.urlencode({"id": "eq." + choice})
            await asyncio.to_thread(
                _tv_supabase_request, "PATCH", "?" + query,
                {"is_active": False, "revoked_at": datetime.datetime.now(datetime.timezone.utc).isoformat()}
            )
            await message.reply_text("✅ کۆدەکە هەڵوەشێندرایەوە.")
        except Exception as exc:
            await message.reply_text(f"❌ هەڵە لە هەڵوەشاندنەوەی کۆد: {exc}")
        return

    if choice == "📺 لیستی کەناڵەکان":
        await show_channel_list(message, context)
    elif choice == "🔎 گەڕانی کەناڵ":
        context.user_data["awaiting_search"] = True
        await message.reply_text("🔎 ناوی کەناڵ یان جۆری کەناڵ بنووسە.")
    elif choice == "📊 ئاماری کەناڵەکان":
        await channel_stats(update, context)
    elif choice == "ℹ️ دۆخی بۆت":
        await status(update, context)
    elif choice == "🔄 نوێکردنەوە":
        context.user_data.clear()
        await start(update, context)
    elif choice == "🧹 پاککردنەوە":
        await stop(update, context)
    elif choice == "📜 ڕێنمایی و لاگ":
        await logs(update, context)
    elif choice == "🆔 ناسنامەی ئەدمین":
        await tvadminid(update, context)
    elif choice == "🔐 دروستکردنی کۆدی TV":
        await tvcode(update, context)
    elif choice == "📋 کۆدەکانی TV":
        await tvcodes(update, context)
    elif choice == "⛔ هەڵوەشاندنەوەی کۆدی TV":
        if not _tv_admin_allowed(update):
            await message.reply_text("⛔ تەنها ئەدمین دەتوانێت ئەم کارە بکات.")
            return
        context.user_data["awaiting_revoke"] = True
        await message.reply_text("ID ـی کۆدی TV بنێرە بۆ هەڵوەشاندنەوەی.")


async def buttons(update: Update, context: ContextTypes.DEFAULT_TYPE):
    query = update.callback_query
    await query.answer()
    if query.data.startswith("page:"):
        page = int(query.data.split(":")[1])
        markup, _ = channel_page(page, context.user_data.get("query", ""))
        await query.edit_message_reply_markup(reply_markup=markup)
        return

    if query.data.startswith("ch:"):
        cid = query.data.split(":", 1)[1]
        channel = CHANNEL_BY_ID.get(cid)
        if not channel:
            await query.message.reply_text("کەناڵ نەدۆزرایەوە.")
            return
        if not PUBLIC_BASE:
            await query.message.reply_text(
                "تونێڵی گشتی ئامادە نییە. تکایە GitHub Actions log بپشکنە و workflow دووبارە Run بکە."
            )
            return
        await query.message.reply_text(
            f"⏳ سەرچاوەی {channel['name']} دەپشکنرێت؛ تەنها v1a1 دەپشکنرێت...",
            disable_web_page_preview=True,
        )
        source = await resolve_source(channel)
        if not source:
            await query.message.reply_text("❌ هیچ سەرچاوەیەکی کارا نەدۆزرایەوە.")
            return
        link = f"{PUBLIC_BASE}/stream/{cid}.ts?key={ACCESS_KEY}"
        if source["mode"] == "muxed":
            source_text = f"🔗 لینکی ڕاستەوخۆ (v1a1):\n{source['url']}"
        else:
            source_text = ("🔗 ڤیدیۆ (v1):\n" + source["video"] +
                           "\n\n🔊 دەنگ (a1):\n" + source["audio"])
        await query.message.reply_text(
            f"✅ سەرچاوەی کارا: {channel['name']}\n🧪 شێواز: {source['mode']}\n\n"
            f"{source_text}\n\n🎬 لینکی یەکگرتوو بۆ VLC:\n{link}",
            disable_web_page_preview=True,
        )


async def status(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text(
        f"🟢 بۆت چالاکە. ژمارەی کەناڵەکان: {len(CHANNELS)}"
    )


async def stop(update: Update, context: ContextTypes.DEFAULT_TYPE):
    context.user_data.clear()
    await update.message.reply_text(
        "گفتوگۆکە پاککرایەوە. بۆ دەستپێکردن /start بنووسە. "
        "ستریمەکانیش کاتێک VLC داخرا یان Workflow کۆتایی هات دەوەستن."
    )


async def restart(update: Update, context: ContextTypes.DEFAULT_TYPE):
    context.user_data.clear()
    await start(update, context)


async def logs(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text(
        "بۆ بینینی log ـەکان: GitHub → Actions → Telegram TV Bot → workflow run → Logs"
    )


def main():
    token = os.getenv("BOT_TOKEN")
    if not token:
        raise RuntimeError("BOT_TOKEN is missing. Add it as a GitHub Actions secret.")
    if not PUBLIC_BASE:
        raise RuntimeError("STREAM_PUBLIC_BASE is missing. The Cloudflare tunnel did not start.")

    application = (
        Application.builder()
        .token(token)
        .post_init(post_init)
        .post_shutdown(post_shutdown)
        .build()
    )
    application.add_handler(CommandHandler("start", start))
    application.add_handler(CommandHandler("search", search))
    application.add_handler(CommandHandler("status", status))
    application.add_handler(CommandHandler("stop", stop))
    application.add_handler(CommandHandler("restart", restart))
    application.add_handler(CommandHandler("logs", logs))
    application.add_handler(CommandHandler("tvadminid", tvadminid))
    application.add_handler(CommandHandler("tvcode", tvcode))
    application.add_handler(CommandHandler("tvcodes", tvcodes))
    application.add_handler(CommandHandler("tvrevoke", tvrevoke))
    application.add_handler(CallbackQueryHandler(buttons))
    application.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, menu_buttons))
    log.info("Loaded %d channels", len(CHANNELS))
    application.run_polling(drop_pending_updates=True)


if __name__ == "__main__":
    main()
