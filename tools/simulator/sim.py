"""Simulated Epson L4150 on 127.0.0.1 (the emulator reaches it as 10.0.2.2). No paper, no real printer.

Print  TCP 9100: decodes each job into out/job-NNN/{raw.prn, log.txt, page-N.png (quarter size)}
Status UDP 161 : SNMP v1. The counter rises PAGE_SECONDS after each page.
Scan   TCP 1865: ESC/I-2. Answers with a test picture; small areas get a card, front and back in turn.

control.txt next to this file changes the behaviour while running; words in it:
  nopaper   out of paper      busy   printing a job from elsewhere      off   no answers at all
"""
import os, re, socket, struct, subprocess, threading, time, zlib

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
PAGE_SECONDS = 4
W, H, Q = 2892, 4125, 4
lock = threading.Lock()
state = {"count": 9000, "busy_until": 0.0, "queue": 0, "jobs": 0, "scans": 0}


def control():
    try:
        return open(os.path.join(HERE, "control.txt")).read().split()
    except OSError:
        return []


def say(text):
    line = time.strftime("%H:%M:%S ") + text
    print(line, flush=True)
    with open(os.path.join(HERE, "sim.log"), "a") as f:
        f.write(line + "\n")


# ---------------------------------------------------------------- printing

class Stream:
    def __init__(self, sock, raw):
        self.sock, self.raw, self.buf = sock, raw, b""

    def take(self, n):
        while len(self.buf) < n:
            data = self.sock.recv(65536)
            if not data:
                raise EOFError(f"{len(self.buf)} bytes left over")
            self.raw.write(data)
            self.buf += data
        out, self.buf = self.buf[:n], self.buf[n:]
        return out


def png(path, rows, width):
    raw = b"".join(b"\0" + bytes(r) for r in rows)
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, len(rows), 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 1)) + chunk(b"IEND", b""))


def unpack(data):
    out, i = bytearray(), 0
    while i < len(data):
        c = data[i]
        if c >= 0x80:
            out += data[i + 1:i + 4] * (257 - c); i += 4
        else:
            n = (c + 1) * 3
            out += data[i + 1:i + 1 + n]; i += 1 + n
    return out


def page_out():
    """One page takes PAGE_SECONDS, one after the other."""
    with lock:
        state["queue"] += 1
        start = max(time.time(), state["busy_until"])
        state["busy_until"] = end = start + PAGE_SECONDS
    def finish():
        time.sleep(max(0, end - time.time()))
        while "nopaper" in control():
            time.sleep(0.3)
        with lock:
            state["count"] += 1
            state["queue"] -= 1
    threading.Thread(target=finish, daemon=True).start()


def print_job(sock):
    with lock:
        state["jobs"] += 1
        n = state["jobs"]
    folder = os.path.join(OUT, f"job-{n:03d}")
    os.makedirs(folder, exist_ok=True)
    log = open(os.path.join(folder, "log.txt"), "w")
    note = lambda t: (log.write(t + "\n"), log.flush())
    say(f"job {n} begins")
    page, rows, inked, blank = 0, None, 0, True
    with open(os.path.join(folder, "raw.prn"), "wb") as raw:
        s = Stream(sock, raw)
        try:
            while True:
                b = s.take(1)
                if b != b"\x1b":
                    if b == b"@":
                        text = b
                        while s.buf[:1] not in (b"\x1b", b""):
                            text += s.take(1)
                        note(f"text {text!r}")
                    elif b != b"\0":
                        note(f"byte {b!r}")
                    continue
                c = s.take(1)
                if c == b"@":
                    note("ESC @")
                elif c == b"\x01":
                    note("exit packet mode")
                elif c == b"(":
                    kind = s.take(1); size = struct.unpack("<H", s.take(2))[0]; body = s.take(size)
                    note(f"ESC ( {kind.decode()} {body!r}")
                    if body.endswith(b"REMOTE1"):
                        while True:
                            name = s.take(2)
                            if name == b"\x1b\0":
                                s.take(2); note("exit remote"); break
                            data = s.take(struct.unpack("<H", s.take(2))[0])
                            note(f"remote {name.decode('latin1')} {data.hex(' ')}")
                            if name == b"NC":
                                say(f"job {n}: NOZZLE CHECK"); page_out()
                            if name == b"CH":
                                say(f"job {n}: HEAD CLEANING, 20 seconds")
                                with lock:
                                    state["busy_until"] = max(time.time(), state["busy_until"]) + 20
                elif c in b"qjpd":
                    size = struct.unpack("<I", s.take(4))[0]; name = s.take(4).decode(); body = s.take(size)
                    if name == "dsnd":
                        y = struct.unpack(">H", body[2:4])[0]
                        blank = False; inked += 1
                        if y % Q == 0:
                            line = unpack(body[7:]) if body[4] else body[7:]
                            small = bytearray((W // Q) * 3)
                            for k in range(3):
                                small[k::3] = line[k::3 * Q][: W // Q]
                            rows[y // Q] = small
                        continue
                    note(f"{c.decode()} {name} {body.hex(' ')}")
                    if name == "sttp":
                        page += 1; blank = True; inked = 0
                        rows = [bytearray(b"\xff" * ((W // Q) * 3)) for _ in range((H + Q - 1) // Q)]
                    if name == "endp":
                        png(os.path.join(folder, f"page-{page}.png"), rows, W // Q)
                        note(f"page {page}: {inked} rows, blank={blank}")
                        say(f"job {n}: page {page} received, blank={blank}")
                        if not blank:
                            page_out()
                else:
                    note(f"ESC {c!r}")
        except (EOFError, OSError) as e:
            note(f"end: {e}")
    log.close()
    sock.close()
    say(f"job {n} over, {page} pages")


# ---------------------------------------------------------------- status

def tlv(tag, value):
    size = bytes([len(value)]) if len(value) < 128 else b"\x82" + struct.pack(">H", len(value))
    return bytes([tag]) + size + value


def oid(text):
    p = [int(x) for x in text.split(".")]
    out = bytes([40 * p[0] + p[1]])
    for x in p[2:]:
        part = [x & 127]; x >>= 7
        while x:
            part.insert(0, x & 127 | 128); x >>= 7
        out += bytes(part)
    return tlv(6, out)


def snmp():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(("127.0.0.1", 161))
    if hasattr(socket, "SIO_UDP_CONNRESET"):
        s.ioctl(socket.SIO_UDP_CONNRESET, False)
    while True:
        try:
            data, who = s.recvfrom(2048)
        except OSError:
            continue
        c = control()
        i = data.find(b"public")
        if i < 0 or "off" in c:
            continue
        i += 6 + 1
        i += 3 if data[i] == 0x82 else 1
        ident = data[i + 2:i + 2 + data[i + 1]]
        with lock:
            printing = time.time() < state["busy_until"] or state["queue"] > 0 or "busy" in c
            count = state["count"]
        device, printer, err = (5, 1, b"\x42") if "nopaper" in c else (2, 4 if printing else 3, b"\0")
        num = lambda v: tlv(2, bytes([v]))
        values = [("1.3.6.1.2.1.25.3.2.1.5.1", num(device)), ("1.3.6.1.2.1.25.3.5.1.1.1", num(printer)),
                  ("1.3.6.1.2.1.25.3.5.1.2.1", tlv(4, err)), ("1.3.6.1.2.1.43.10.2.1.4.1.1", tlv(0x41, struct.pack(">I", count))),
                  ("1.3.6.1.2.1.25.3.2.1.3.1", tlv(4, b"EPSON L4150 Series")),
                  ("1.3.6.1.2.1.2.2.1.6.1", tlv(4, bytes.fromhex("02aabbccddee")))]
        body = tlv(0x30, b"".join(tlv(0x30, oid(o) + v) for o, v in values))
        pdu = tlv(0xA2, tlv(2, ident) + tlv(2, b"\0") + tlv(2, b"\0") + body)
        s.sendto(tlv(0x30, tlv(2, b"\0") + tlv(4, b"public") + pdu), who)


# ---------------------------------------------------------------- scanning

def picture(dpi, w, h, grey):
    state["scans"] += 1
    n = state["scans"]
    path = os.path.join(OUT, f"scan-{n:03d}.jpg")
    font = "fontfile='C\\:/Windows/Fonts/arial.ttf'"
    if w * h < dpi * dpi * 40:  # smaller than half a page: a card, slightly crooked, 2 mm from the corner
        cw, ch = round(85.6 / 25.4 * dpi), round(54 / 25.4 * dpi)
        colour, name = ("0x9cc4f0", "FRONT") if n % 2 else ("0xf0c49c", "BACK")
        off = round(2 / 25.4 * dpi)
        graph = (f"color=c={colour}:s={cw}x{ch}:d=1,drawbox=0:0:iw:ih:black:{max(2, dpi // 60)},"
                 f"drawtext={font}:text='{name} {n}':fontsize={dpi // 2}:x=(w-tw)/2:y=(h-th)/2,"
                 f"rotate=0.01:c=white:ow=iw+20:oh=ih+20[card];"
                 f"color=c=white:s={w}x{h}:d=1[glass];[glass][card]overlay={off}:{off}")
    else:
        graph = (f"color=c=white:s={w}x{h}:d=1,drawbox=100:100:iw-200:ih-200:steelblue:8,"
                 f"drawtext={font}:text='Scanned page {n}':fontsize={dpi // 2}:x=(w-tw)/2:y=h/4")
    if grey:
        graph += ",format=gray"
    cmd = ["ffmpeg", "-y", "-v", "error", "-filter_complex", graph, "-frames:v", "1", "-q:v", "3", path]
    subprocess.run(cmd, check=True)
    return open(path, "rb").read()


def exact(sock, n):
    b = b""
    while len(b) < n:
        d = sock.recv(n - len(b))
        if not d:
            raise EOFError
        b += d
    return b


def scan(sock):
    def packet(body):
        sock.sendall(b"IS\x20\0\0\x0c" + struct.pack(">I", len(body)) + b"\0\0" + body)
    head = lambda t: packet(t.encode().ljust(64, b"\0"))
    try:
        packet(b"\0\0\0")
        want, image, at, pending = 0, None, 0, b""
        while True:
            h = exact(sock, 12)
            body = exact(sock, struct.unpack(">I", h[6:10])[0])
            kind = h[2] * 256 + h[3]
            if kind == 0x2100:
                packet(b"\x06")
            elif kind == 0x2101:
                packet(b"\x06"); say("scanner released"); return
            elif kind == 0x2000:
                data = body[8:]
                if data == b"\x1c\x58":
                    packet(b"\x06"); continue
                if want:
                    want = 0
                    text = data.decode(); say("scan settings " + text)
                    m = re.search(r"#RSMd(\d+).*#ACQi(\d+)i(\d+)i(\d+)i(\d+)", text)
                    dpi, x, y, w, ht = map(int, m.groups())
                    image, at = picture(dpi, w, ht, "M008" in text), 0
                    head("PARAx0000000#parOK  "); continue
                if not data:
                    packet(pending); continue
                name = data[:4].decode()
                if name == "PARA":
                    want = int(data[5:12], 16); packet(b""); continue
                if name == "TRDT":
                    time.sleep(2)
                if name != "IMG ":
                    say("scanner " + name); head(f"{name}x0000000#    "); continue
                time.sleep(0.3)
                pending = image[at:at + 65536]; at += len(pending)
                head("IMG x%07x" % len(pending) + ("#peni0001648i0002338" if at >= len(image) else ""))
    except (EOFError, OSError) as e:
        say(f"scanner connection closed {e!r}")
    finally:
        sock.close()


def serve(port, handler):
    s = socket.socket()
    s.bind(("127.0.0.1", port))
    s.listen(5)
    while True:
        c, _ = s.accept()
        if "off" in control():
            c.close(); continue
        threading.Thread(target=handler, args=(c,), daemon=True).start()


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    state["jobs"] = max([int(d[4:]) for d in os.listdir(OUT) if d.startswith("job-")], default=0)
    threading.Thread(target=snmp, daemon=True).start()
    threading.Thread(target=serve, args=(1865, scan), daemon=True).start()
    say("simulator ready")
    serve(9100, print_job)
