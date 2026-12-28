//! Ogg files with Opus inside (RFC 3533 and RFC 7845): writing, reading and rescue after a crash.

use std::{
    fs::File,
    io::{self, BufReader, Read, Seek, SeekFrom, Write},
};

/// Positions inside Opus files always count 48,000 samples per second.
const RATE: u64 = 48_000;
/// Sound that a decoder needs before the wanted spot to find its state again.
pub const PREROLL: u64 = 3_840;
const NO_POSITION: u64 = u64::MAX;

const CONTINUED: u8 = 1;
const FIRST: u8 = 2;
const LAST: u8 = 4;

const CRC_TABLE: [u32; 256] = {
    let mut table = [0u32; 256];
    let mut i = 0;
    while i < 256 {
        let mut r = (i as u32) << 24;
        let mut bit = 0;
        while bit < 8 {
            r = if r & 0x8000_0000 != 0 { (r << 1) ^ 0x04c1_1db7 } else { r << 1 };
            bit += 1;
        }
        table[i] = r;
        i += 1;
    }
    table
};

fn crc(bytes: &[u8]) -> u32 {
    bytes.iter().fold(0, |crc, &b| (crc << 8) ^ CRC_TABLE[((crc >> 24) as u8 ^ b) as usize])
}

fn invalid(text: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, text)
}

/// Samples in a packet, read from its first bytes (RFC 6716, section 3.1).
pub fn packet_samples(packet: &[u8]) -> u64 {
    let Some(&toc) = packet.first() else { return 0 };
    let config = toc >> 3;
    let frame = match config {
        0..=11 => [480, 960, 1920, 2880][(config & 3) as usize],
        12..=15 => [480, 960][(config & 1) as usize],
        _ => [120, 240, 480, 960][(config & 3) as usize],
    };
    let count = match toc & 3 {
        0 => 1,
        1 | 2 => 2,
        _ => packet.get(1).map_or(0, |b| (b & 63) as u64),
    };
    frame * count
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct OpusHead {
    pub channels: u8,
    /// Samples at the start that belong to the encoder, not to the sound.
    pub pre_skip: u16,
    pub input_rate: u32,
    /// Volume change that players apply, in 1/256 dB.
    pub gain: i16,
}

impl OpusHead {
    fn to_bytes(&self) -> Vec<u8> {
        let mut out = b"OpusHead\x01".to_vec();
        out.push(self.channels);
        out.extend(self.pre_skip.to_le_bytes());
        out.extend(self.input_rate.to_le_bytes());
        out.extend(self.gain.to_le_bytes());
        out.push(0);
        out
    }

    fn parse(packet: &[u8]) -> io::Result<Self> {
        if packet.len() < 19 || &packet[..8] != b"OpusHead" || packet[8] & 0xf0 != 0 {
            return Err(invalid("not an Opus file"));
        }
        let head = Self {
            channels: packet[9],
            pre_skip: u16::from_le_bytes([packet[10], packet[11]]),
            input_rate: u32::from_le_bytes(packet[12..16].try_into().unwrap()),
            gain: i16::from_le_bytes([packet[16], packet[17]]),
        };
        if packet[18] > 1 || !(1..=2).contains(&head.channels) {
            return Err(invalid("only mono and stereo are supported"));
        }
        Ok(head)
    }
}

fn tags(vendor: &str, comments: &[(&str, &str)]) -> Vec<u8> {
    let mut out = b"OpusTags".to_vec();
    let mut text = |t: &str| {
        out.extend((t.len() as u32).to_le_bytes());
        out.extend(t.as_bytes());
    };
    text(vendor);
    let used: Vec<String> = comments.iter().filter(|(_, v)| !v.is_empty()).map(|(k, v)| format!("{k}={v}")).collect();
    out.extend((used.len() as u32).to_le_bytes());
    for c in used {
        out.extend((c.len() as u32).to_le_bytes());
        out.extend(c.as_bytes());
    }
    out
}

/// Writes one page about every second. Every page is complete in itself, so whatever happens to the
/// phone, all but the last second can be played.
pub struct OggWriter {
    file: File,
    serial: u32,
    sequence: u32,
    lacing: Vec<u8>,
    body: Vec<u8>,
    /// Samples up to the end of the packets given so far, including the pre-skip.
    position: u64,
    page_start: u64,
    pub bytes: u64,
}

impl OggWriter {
    pub fn new(file: File, head: &OpusHead, vendor: &str, comments: &[(&str, &str)]) -> io::Result<Self> {
        let nanos = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(1, |d| d.as_nanos());
        let mut writer = Self {
            file,
            serial: (nanos ^ (nanos >> 32)) as u32,
            sequence: 0,
            lacing: Vec::with_capacity(255),
            body: Vec::with_capacity(16 * 1024),
            position: 0,
            page_start: 0,
            bytes: 0,
        };
        writer.add(&head.to_bytes());
        writer.flush_page(FIRST, 0)?;
        writer.add(&tags(vendor, comments));
        writer.flush_page(0, 0)?;
        Ok(writer)
    }

    pub fn position(&self) -> u64 {
        self.position
    }

    fn add(&mut self, packet: &[u8]) {
        self.lacing.extend(std::iter::repeat_n(255, packet.len() / 255));
        self.lacing.push((packet.len() % 255) as u8);
        self.body.extend(packet);
    }

    pub fn packet(&mut self, packet: &[u8], samples: u64) -> io::Result<()> {
        // One packet is at most 3,825 bytes, 16 lacing values.
        if self.lacing.len() + packet.len() / 255 + 1 > 255 || self.position - self.page_start >= RATE {
            self.flush_page(0, self.position)?;
        }
        self.add(packet);
        self.position += samples;
        Ok(())
    }

    /// Closes the file. `end` is the position of the last wanted sample, including the pre-skip.
    pub fn finish(mut self, end: u64) -> io::Result<u64> {
        self.flush_page(LAST, end.min(self.position))?;
        self.file.sync_all()?;
        Ok(self.bytes)
    }

    fn flush_page(&mut self, flags: u8, position: u64) -> io::Result<()> {
        let mut page = Vec::with_capacity(27 + self.lacing.len() + self.body.len());
        page.extend(b"OggS\0");
        page.push(flags);
        page.extend(position.to_le_bytes());
        page.extend(self.serial.to_le_bytes());
        page.extend(self.sequence.to_le_bytes());
        page.extend([0; 4]);
        page.push(self.lacing.len() as u8);
        page.extend(&self.lacing);
        page.extend(&self.body);
        let sum = crc(&page);
        page[22..26].copy_from_slice(&sum.to_le_bytes());
        self.file.write_all(&page)?;
        self.bytes += page.len() as u64;
        self.sequence += 1;
        self.page_start = self.position;
        self.lacing.clear();
        self.body.clear();
        Ok(())
    }
}

struct Page {
    flags: u8,
    position: u64,
    serial: u32,
    lacing: Vec<u8>,
    offset: u64,
    body_len: u64,
}

impl Page {
    /// Reads the header of the page that starts here; `None` at the end of the file or where it is damaged.
    fn read_header(input: &mut impl Read, offset: u64) -> io::Result<Option<(Self, Vec<u8>)>> {
        let mut header = vec![0; 27];
        match input.read_exact(&mut header) {
            Err(e) if e.kind() == io::ErrorKind::UnexpectedEof => return Ok(None),
            other => other?,
        }
        if &header[..5] != b"OggS\0" {
            return Ok(None);
        }
        let mut lacing = vec![0; header[26] as usize];
        match input.read_exact(&mut lacing) {
            Err(e) if e.kind() == io::ErrorKind::UnexpectedEof => return Ok(None),
            other => other?,
        }
        let page = Self {
            flags: header[5],
            position: u64::from_le_bytes(header[6..14].try_into().unwrap()),
            serial: u32::from_le_bytes(header[14..18].try_into().unwrap()),
            body_len: lacing.iter().map(|&l| l as u64).sum(),
            offset,
            lacing,
        };
        header.extend(&page.lacing);
        Ok(Some((page, header)))
    }

    fn len(&self) -> u64 {
        27 + self.lacing.len() as u64 + self.body_len
    }
}

#[derive(Clone, Copy)]
struct IndexEntry {
    offset: u64,
    /// Position at the end of the last packet that ends on this page.
    position: u64,
}

/// Reads packets and jumps to any spot without reading what lies before it.
pub struct OggReader {
    file: BufReader<File>,
    pub head: OpusHead,
    serial: u32,
    index: Vec<IndexEntry>,
    /// Position of the last wanted sample, including the pre-skip.
    pub end: u64,
    next_page: u64,
    file_len: u64,
    queue: std::collections::VecDeque<Vec<u8>>,
    partial: Vec<u8>,
    /// Position at which the next packet starts.
    pub position: u64,
}

impl OggReader {
    pub fn open(file: File) -> io::Result<Self> {
        let file_len = file.metadata()?.len();
        let mut file = BufReader::with_capacity(8 * 1024, file);
        let mut packets: Vec<Vec<u8>> = Vec::new();
        let mut partial = Vec::new();
        let mut offset = 0;
        let mut serial = 0;
        // The first two packets describe the sound; pictures can make the second one large.
        while packets.len() < 2 {
            let Some((page, _)) = Page::read_header(&mut file, offset)? else {
                return Err(invalid("not an Ogg file"));
            };
            if page.body_len > file_len || offset > 64 << 20 {
                return Err(invalid("damaged header"));
            }
            let mut body = vec![0; page.body_len as usize];
            file.read_exact(&mut body)?;
            if offset == 0 {
                serial = page.serial;
            }
            if page.serial == serial {
                split(&page.lacing, &body, &mut partial, |p| packets.push(p));
            }
            offset += page.len();
        }
        let head = OpusHead::parse(&packets[0])?;
        if !packets[1].starts_with(b"OpusTags") {
            return Err(invalid("not an Opus file"));
        }

        let audio_start = offset;
        let mut index = Vec::new();
        let mut end = 0;
        while let Some((page, _)) = Page::read_header(&mut file, offset)? {
            if page.serial == serial {
                if offset + page.len() > file_len {
                    break;
                }
                if page.position != NO_POSITION {
                    index.push(IndexEntry { offset, position: page.position });
                    end = page.position;
                }
                if page.flags & LAST != 0 {
                    break;
                }
            }
            file.seek_relative(page.body_len as i64)?;
            offset += page.len();
        }
        let mut reader = Self {
            file,
            head,
            serial,
            index,
            end,
            next_page: audio_start,
            file_len,
            queue: Default::default(),
            partial: Vec::new(),
            position: 0,
        };
        reader.go_to(audio_start, 0)?;
        Ok(reader)
    }

    /// Length of the sound without the pre-skip, in samples.
    pub fn samples(&self) -> u64 {
        self.end.saturating_sub(self.head.pre_skip as u64)
    }

    pub fn next_packet(&mut self) -> io::Result<Option<Vec<u8>>> {
        while self.queue.is_empty() {
            if self.next_page >= self.file_len {
                return Ok(None);
            }
            let Some((page, header)) = Page::read_header(&mut self.file, self.next_page)? else { return Ok(None) };
            if self.next_page + page.len() > self.file_len {
                return Ok(None);
            }
            let mut bytes = header;
            let start = bytes.len();
            bytes.resize(start + page.body_len as usize, 0);
            self.file.read_exact(&mut bytes[start..])?;
            self.next_page += page.len();
            if page.serial != self.serial {
                continue;
            }
            if page.flags & CONTINUED == 0 {
                self.partial.clear();
            }
            let mut skip_first = page.flags & CONTINUED != 0 && self.partial.is_empty();
            let queue = &mut self.queue;
            split(&page.lacing, &bytes[start..], &mut self.partial, |p| {
                // After a jump the first packet can be the end of one whose start was not read.
                if !std::mem::take(&mut skip_first) {
                    queue.push_back(p);
                }
            });
            if page.flags & LAST != 0 {
                self.next_page = self.file_len;
            }
        }
        let packet = self.queue.pop_front();
        self.position += packet.as_deref().map_or(0, packet_samples);
        Ok(packet)
    }

    /// Goes to a page from which `target` can be decoded cleanly. The next packet starts at `position`.
    pub fn seek(&mut self, target: u64) -> io::Result<()> {
        let from = target.saturating_sub(PREROLL);
        // The first page whose packets end after `from`. Its first packet starts where the page before ends.
        let page = self.index.partition_point(|e| e.position <= from);
        let start = if page == 0 { 0 } else { self.index[page - 1].position };
        let Some(entry) = self.index.get(page).or(self.index.last()).copied() else { return Ok(()) };
        if page >= self.index.len() {
            self.next_page = self.file_len;
            self.queue.clear();
            self.position = self.end;
            return Ok(());
        }
        self.go_to(entry.offset, start)
    }

    fn go_to(&mut self, offset: u64, position: u64) -> io::Result<()> {
        self.file.seek(SeekFrom::Start(offset))?;
        self.next_page = offset;
        self.queue.clear();
        self.partial.clear();
        self.position = position;
        Ok(())
    }
}

fn split(lacing: &[u8], body: &[u8], partial: &mut Vec<u8>, mut done: impl FnMut(Vec<u8>)) {
    let mut at = 0;
    for &len in lacing {
        partial.extend(&body[at..at + len as usize]);
        at += len as usize;
        if len < 255 {
            done(std::mem::take(partial));
        }
    }
}

/// Makes a file playable that was never closed: cuts off a half-written end and marks the last whole
/// page as the end. Returns the length in samples, or `None` when there is no sound in it.
pub fn repair(file: &mut File) -> io::Result<Option<u64>> {
    file.seek(SeekFrom::Start(0))?;
    let mut offset = 0;
    let mut pages = 0;
    let mut pre_skip = 0;
    let mut last: Option<(u64, Vec<u8>, u64)> = None;
    {
        let mut input = BufReader::new(&mut *file);
        while let Some((page, mut bytes)) = Page::read_header(&mut input, offset)? {
            let start = bytes.len();
            bytes.resize(start + page.body_len as usize, 0);
            match input.read_exact(&mut bytes[start..]) {
                Err(e) if e.kind() == io::ErrorKind::UnexpectedEof => break,
                other => other?,
            }
            let stored = u32::from_le_bytes(bytes[22..26].try_into().unwrap());
            bytes[22..26].fill(0);
            if crc(&bytes) != stored {
                break;
            }
            offset += page.len();
            pages += 1;
            if pages == 1 {
                pre_skip = OpusHead::parse(&bytes[start..])?.pre_skip as u64;
            }
            if pages > 2 {
                last = Some((page.offset, bytes, page.position));
            }
        }
    }
    let Some((at, mut bytes, position)) = last else { return Ok(None) };
    bytes[5] |= LAST;
    let sum = crc(&bytes);
    bytes[22..26].copy_from_slice(&sum.to_le_bytes());
    file.set_len(offset)?;
    file.seek(SeekFrom::Start(at))?;
    file.write_all(&bytes)?;
    file.sync_all()?;
    Ok(Some(position.saturating_sub(pre_skip)))
}

/// Copies a part of a recording without encoding it again, so nothing is lost.
pub fn copy_part(source: File, target: File, from: u64, to: u64, vendor: &str, comments: &[(&str, &str)]) -> io::Result<u64> {
    let mut reader = OggReader::open(source)?;
    let skip = reader.head.pre_skip as u64;
    let first = from + skip;
    let last = (to + skip).min(reader.end);
    if last <= first {
        return Err(invalid("nothing selected"));
    }
    reader.seek(first)?;
    // Leave out whole packets that are not needed to warm up the decoder.
    let mut start = reader.position;
    let mut packet = reader.next_packet()?;
    while let Some(p) = &packet {
        if reader.position + PREROLL > first || reader.position + PREROLL >= last {
            break;
        }
        let _ = p;
        start = reader.position;
        packet = reader.next_packet()?;
    }
    let head = OpusHead { pre_skip: (first - start) as u16, ..reader.head.clone() };
    let mut writer = OggWriter::new(target, &head, vendor, comments)?;
    let mut at = start;
    while let Some(p) = packet {
        let samples = packet_samples(&p);
        writer.packet(&p, samples)?;
        at += samples;
        if at >= last {
            break;
        }
        packet = reader.next_packet()?;
    }
    writer.finish(last - start)?;
    Ok(last - first)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn temp(name: &str) -> PathBuf {
        std::env::temp_dir().join(format!("sadaa-ogg-{}-{name}", std::process::id()))
    }

    fn open(path: &PathBuf) -> File {
        File::options().read(true).write(true).open(path).unwrap()
    }

    const HEAD: OpusHead = OpusHead { channels: 1, pre_skip: 312, input_rate: 48_000, gain: 0 };

    /// 20 ms packets that carry their own number. TOC 0x78: hybrid fullband, 20 ms, mono.
    fn write(name: &str, packets: u32) -> PathBuf {
        let path = temp(name);
        let mut w = OggWriter::new(File::create(&path).unwrap(), &HEAD, "test", &[("TITLE", "Sadaa"), ("EMPTY", "")]).unwrap();
        for n in 0..packets {
            let mut p = vec![0x78];
            p.extend(n.to_le_bytes());
            p.resize(5 + (n as usize * 37) % 700, 7);
            w.packet(&p, 960).unwrap();
        }
        w.finish(packets as u64 * 960 - 100).unwrap();
        path
    }

    fn number(p: &[u8]) -> u32 {
        u32::from_le_bytes(p[1..5].try_into().unwrap())
    }

    #[test]
    fn known_checksum() {
        // Check value of CRC-32 with polynomial 0x04c11db7, no reflection, start 0, as Ogg uses it.
        assert_eq!(crc(b"123456789"), 0x89a1897f);
    }

    #[test]
    fn packet_lengths() {
        assert_eq!(packet_samples(&[0x78]), 960);
        assert_eq!(packet_samples(&[0x18 | 0]), 2880);
        assert_eq!(packet_samples(&[0x79]), 1920);
        assert_eq!(packet_samples(&[0x7b, 3]), 2880);
        assert_eq!(packet_samples(&[]), 0);
    }

    #[test]
    fn round_trip_and_seek() {
        let path = write("round", 1000);
        let mut r = OggReader::open(open(&path)).unwrap();
        assert_eq!(r.head, HEAD);
        assert_eq!(r.samples(), 1000 * 960 - 100 - 312);
        for n in 0..1000 {
            assert_eq!(number(&r.next_packet().unwrap().unwrap()), n);
        }
        assert!(r.next_packet().unwrap().is_none());
        for target in [0, 5_000, 47_999, 48_000, 500_123, 959_000] {
            r.seek(target).unwrap();
            let start = r.position;
            assert!(start + PREROLL <= target || start == 0, "{target}: starts at {start}");
            assert!(target - start < 60_000);
            assert_eq!(number(&r.next_packet().unwrap().unwrap()) as u64, start / 960);
        }
        r.seek(5_000_000).unwrap();
        assert!(r.next_packet().unwrap().is_none());
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn repair_after_a_crash() {
        let path = write("crash", 1000);
        let full = std::fs::metadata(&path).unwrap().len();
        for cut in [1, 5_000, full / 2, full - 4_000] {
            let copy = temp("crash-copy");
            std::fs::copy(&path, &copy).unwrap();
            open(&copy).set_len(full - cut).unwrap();
            let samples = repair(&mut open(&copy)).unwrap();
            if let Some(samples) = samples {
                let mut r = OggReader::open(open(&copy)).unwrap();
                assert_eq!(r.samples(), samples);
                let mut count = 0;
                while let Some(p) = r.next_packet().unwrap() {
                    assert_eq!(number(&p), count);
                    count += 1;
                }
                assert_eq!(count as u64 * 960, samples + 312);
            } else {
                assert!(cut > full / 2);
            }
            // A second rescue changes nothing.
            let before = std::fs::read(&copy).unwrap();
            assert_eq!(repair(&mut open(&copy)).unwrap(), samples);
            assert_eq!(std::fs::read(&copy).unwrap(), before);
            std::fs::remove_file(copy).unwrap();
        }
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn foreign_files_are_refused_without_panic() {
        let path = temp("foreign");
        for content in [&b""[..], b"OggS", b"RIFF....WAVEfmt ", &[0xff; 4096], b"OggS\0\x02aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"] {
            std::fs::write(&path, content).unwrap();
            assert!(OggReader::open(open(&path)).is_err());
            assert!(!matches!(repair(&mut open(&path)), Ok(Some(_))));
        }
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn copies_a_part_exactly() {
        let path = write("part", 1000);
        for (from, to) in [(0, 48_000), (100_000, 300_000), (3_000, 3_500), (900_000, 9_999_999)] {
            let target = temp("part-copy");
            let length = copy_part(open(&path), File::create(&target).unwrap(), from, to, "test", &[]).unwrap();
            let end = to.min(1000 * 960 - 100 - 312);
            assert_eq!(length, end - from);
            let mut r = OggReader::open(open(&target)).unwrap();
            assert_eq!(r.samples(), length);
            let first = number(&r.next_packet().unwrap().unwrap()) as u64 * 960;
            assert_eq!(first + r.head.pre_skip as u64, from + 312, "starts at the right sample");
            assert!(first == 0 || r.head.pre_skip as u64 >= PREROLL, "enough warm-up");
            std::fs::remove_file(target).unwrap();
        }
        std::fs::remove_file(path).unwrap();
    }
}
