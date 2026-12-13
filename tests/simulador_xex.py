#!/usr/bin/env python3
"""Simulador do Xbox360Stream.xex para testar o receptor sem o console.

Conecta no receptor (app Android ou HostReceiver de teste), confere os
comandos iniciais e envia pacotes no formato real do protocolo:
status, frames JPEG, frames I420 e audio PCM 48 kHz/16 bits.

Uso: python3 simulador_xex.py [host] [porta]
Padrao: 127.0.0.1 36001 (HostReceiver). Para testar no celular:
python3 simulador_xex.py <IP-do-celular> 36000
"""
import base64
import math
import socket
import struct
import sys
import time

MAGIC = 0x48593337
FMT = ">IBBHHHIIII"

# JPEG 1x1 valido (o receptor decodifica de verdade no celular).
JPEG_1PX = base64.b64decode(
    "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////"
    "2wBDAf//////////////////////////////////////////////////////////////////////////////////////wAARCAABAAEDASIAAhEBAxEB"
    "/8QAFAABAAAAAAAAAAAAAAAAAAAACf/EABQQAQAAAAAAAAAAAAAAAAAAAAD/xAAUAQEAAAAAAAAAAAAAAAAAAAAA"
    "/8QAFBEBAAAAAAAAAAAAAAAAAAAAAP/aAAwDAQACEQMRAD8AvwH/2Q=="
)


def pacote(codec, mode, w, h, quality, payload, frame_no=0, capture_us=0, encode_us=0):
    header = struct.pack(FMT, MAGIC, codec, mode, w, h, quality,
                         len(payload), frame_no, capture_us, encode_us)
    return header + payload


def main():
    host = sys.argv[1] if len(sys.argv) > 1 else "127.0.0.1"
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 36001
    sock = socket.create_connection((host, port), timeout=10)
    sock.settimeout(5)

    comandos = sock.recv(64)
    print("Comandos iniciais recebidos:", comandos)
    esperado = b"DQTWZJ~LLO"
    if comandos != esperado:
        print("AVISO: comandos diferentes do padrao (preset/audio podem ter mudado no app)")

    sock.sendall(pacote(0, 0, 0, 0, 0, b"AV_STREAM_V38_CONNECTED"))
    sock.sendall(pacote(0, 0, 0, 0, 0, b"AUDIO_HOOK_INSTALLED"))

    # 30 frames JPEG 640x480 (payload e um JPEG pequeno; w/h do cabecalho
    # sao os reais do stream) + 20 pacotes de audio senoidal 440 Hz.
    for i in range(30):
        sock.sendall(pacote(1, 20, 640, 480, 60, JPEG_1PX,
                            frame_no=i + 1, capture_us=8000, encode_us=4000))
        if i % 3 == 0 and i // 3 < 20:
            amostras = []
            for n in range(512):
                v = int(12000 * math.sin(2 * math.pi * 440 * (i * 512 + n) / 48000))
                amostras.append(struct.pack("<hh", v, v))
            sock.sendall(pacote(3, 0, 2, 16, 48000, b"".join(amostras),
                                capture_us=0x1234))
        time.sleep(0.01)
    # Completa os 20 pacotes de audio.
    for i in range(10):
        amostras = [struct.pack("<hh", 0, 0)] * 512
        sock.sendall(pacote(3, 0, 2, 16, 48000, b"".join(amostras),
                            capture_us=0x1234))

    # 2 frames I420 320x240.
    w, h = 320, 240
    i420 = bytes([128]) * (w * h) + bytes([128]) * (w * h // 2)
    for i in range(2):
        sock.sendall(pacote(2, 19, w, h, 0, i420, frame_no=100 + i))

    sock.sendall(pacote(0, 0, 0, 0, 0, b"STOPPING_WORKERS"))
    sock.sendall(pacote(0, 0, 0, 0, 0, b"SAFE_TO_UNLOAD"))
    time.sleep(0.2)
    sock.close()
    print("Simulacao enviada: 4 status, 30 JPEG, 2 I420, 20 audio.")


if __name__ == "__main__":
    main()
