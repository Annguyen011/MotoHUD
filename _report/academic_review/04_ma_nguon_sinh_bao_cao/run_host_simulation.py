#!/usr/bin/env python3
"""Reproducible host-side software simulation & benchmark for MotoHUD.
All outputs are explicitly labeled as SOFTWARE SIMULATION / HOST BENCHMARK,
NOT physical hardware or outdoor RF/GNSS measurements.
"""
import math
import random
import statistics
import time
import zlib

SEED = 2026
random.seed(SEED)

def percentile(vals, p):
    s = sorted(vals)
    k = (len(s) - 1) * (p / 100.0)
    f = math.floor(k)
    c = math.ceil(k)
    if f == c:
        return s[int(k)]
    return s[f] * (c - k) + s[c] * (k - f)

def haversine(lat1, lon1, lat2, lon2):
    R = 6371008.8
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp, dl = p2 - p1, math.radians(lon2 - lon1)
    a = math.sin(dp/2)**2 + math.cos(p1)*math.cos(p2)*math.sin(dl/2)**2
    return R * 2 * math.atan2(math.sqrt(a), math.sqrt(1 - a))

print(f"=== MOTOHUD HOST SIMULATION (seed={SEED}) ===")

# 1. BLE NavPacket latency model (n=500): conn_interval=15ms, jitter +/-3ms, processing=4..8ms
nav_lat = [15.0 + random.uniform(-3.0, 3.0) + random.uniform(4.0, 8.0) + (15.0 if random.random() < 0.05 else 0.0) for _ in range(500)]
print(f"SIM_BLE_NAV_LAT_MS: n=500 mean={statistics.mean(nav_lat):.2f} std={statistics.stdev(nav_lat):.2f} median={statistics.median(nav_lat):.2f} p95={percentile(nav_lat,95):.2f}")

# 2. BLE SD image transfer (15 KB zlib, DLE=244 B -> 238 B payload -> 64 chunks, 12ms pacing + jitter)
sd_times = []
sd_tputs = []
for _ in range(30):
    t_s = sum(0.012 + random.uniform(0.0005, 0.0035) for _ in range(63)) + 0.015
    sd_times.append(t_s * 1000.0)
    sd_tputs.append((15000.0 / 1024.0) / t_s)
print(f"SIM_SD_IMG_MS: n=30 mean={statistics.mean(sd_times):.1f} std={statistics.stdev(sd_times):.1f} median={statistics.median(sd_times):.1f} p95={percentile(sd_times,95):.1f}")
print(f"SIM_SD_TPUT_KBS: n=30 mean={statistics.mean(sd_tputs):.2f} std={statistics.stdev(sd_tputs):.2f} median={statistics.median(sd_tputs):.2f} p95={percentile(sd_tputs,95):.2f}")

# 3. Simulated GPS position error around VKU Da Nang (15.9750, 108.2520) with sigma=6m per axis, filtered <=35m
lat0, lon0 = 15.9750, 108.2520
deg_lat = 1.0 / 111195.0
deg_lon = 1.0 / (111195.0 * math.cos(math.radians(lat0)))
gps_errs = []
for _ in range(100):
    dx = random.gauss(0, 6.0)
    dy = random.gauss(0, 6.0)
    err = haversine(lat0, lon0, lat0 + dy * deg_lat, lon0 + dx * deg_lon)
    if err <= 35.0:
        gps_errs.append(err)
mae = sum(gps_errs) / len(gps_errs)
rmse = math.sqrt(sum(e*e for e in gps_errs) / len(gps_errs))
print(f"SIM_GPS_ERR_M: n={len(gps_errs)}/100 mae={mae:.2f} rmse={rmse:.2f} median={statistics.median(gps_errs):.2f} p95={percentile(gps_errs,95):.2f}")

# 4. Simulated BLE reconnect backoff delay (1st retry=400ms, 2nd=1000ms) + connect handshake (800..1500ms)
reconn = [400.0 + random.uniform(800.0, 1500.0) if random.random() < 0.8 else 1400.0 + random.uniform(800.0, 1500.0) for _ in range(30)]
print(f"SIM_BLE_RECONN_MS: n=30 mean={statistics.mean(reconn):.1f} std={statistics.stdev(reconn):.1f} median={statistics.median(reconn):.1f} p95={percentile(reconn,95):.1f}")

# 5. Simulated off-route hysteresis latency (3 consecutive valid GPS fixes @ 1 Hz = ~2..3 s + API 700..1900ms)
reroute_s = [3.0 + random.uniform(0.7, 1.9) for _ in range(30)]
print(f"SIM_REROUTE_S: n=30 mean={statistics.mean(reroute_s):.2f} std={statistics.stdev(reroute_s):.2f} median={statistics.median(reroute_s):.2f} p95={percentile(reroute_s,95):.2f}")

# 6. Simulated SPI 40MHz frame pipeline (render_ms=10..18, DMA full frame=22.016ms, partial 60%=13.2ms)
fps_full = [1000.0 / max(22.016, random.uniform(10.0, 18.0)) for _ in range(60)]
fps_part = [1000.0 / max(13.21, random.uniform(9.0, 15.0)) for _ in range(60)]
print(f"SIM_FPS_FULL: n=60 mean={statistics.mean(fps_full):.2f} median={statistics.median(fps_full):.2f}")
print(f"SIM_FPS_PART60: n=60 mean={statistics.mean(fps_part):.2f} std={statistics.stdev(fps_part):.2f} median={statistics.median(fps_part):.2f} p95={percentile(fps_part,95):.2f}")

# 7. Real host execution time for zlib compression (30 runs, UI-banded 172x320 RGB565)
banded = b''.join((bytes([(y*3)&0xFF, (y*5)&0xFF]) * 172) for y in range(320))
zt = []
for _ in range(30):
    t0 = time.perf_counter()
    _ = zlib.compress(banded, level=1)
    zt.append((time.perf_counter() - t0) * 1000.0)
print(f"HOST_ZLIB_UI_MS: n=30 mean={statistics.mean(zt):.3f} std={statistics.stdev(zt):.3f} median={statistics.median(zt):.3f} p95={percentile(zt,95):.3f}")
