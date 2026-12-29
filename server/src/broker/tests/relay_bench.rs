use super::*;
use airhand_proto::SessionHeader;

/// Compare one, two and four video lanes at the same per-screen load.
#[tokio::test(flavor = "multi_thread", worker_threads = 4)]
#[ignore = "manual loopback relay benchmark"]
async fn multi_display_relay_bench() {
    const FRAMES: usize = 120;
    const SIZE: usize = 16 * 1024;
    let (_broker, cfg) = start().await;
    let (mut host, id) = register(&cfg, None).await;
    let mut controller = connect_signal(&cfg, Role::Controller, None).await.unwrap();
    let sid = ask(&mut controller, 1, id.code, None)
        .await
        .unwrap()
        .session_id;
    assert!(matches!(next(&mut host).await, ServerMsg::Incoming { .. }));
    let payload = vec![0x5a; SIZE];
    for screens in [1u8, 2, 4] {
        let mut times = Vec::with_capacity(FRAMES);
        let mut tick = tokio::time::interval(Duration::from_secs_f64(1.0 / 30.0));
        let start = Instant::now();
        for _ in 0..FRAMES {
            tick.tick().await;
            let sent = Instant::now();
            timeout(Duration::from_secs(3), async {
                for index in 0..screens {
                    let mut stream = open_lane(&host.conn, sid, SessionLane::Video(index))
                        .await
                        .unwrap();
                    stream.write_all(&payload).await.unwrap();
                    stream.finish().unwrap();
                }
                let mut seen = [false; airhand_proto::MAX_STREAMS as usize];
                for _ in 0..screens {
                    let mut recv = controller.conn.accept_uni().await.unwrap();
                    let mut header = [0; SessionHeader::LEN];
                    recv.read_exact(&mut header).await.unwrap();
                    let header = SessionHeader::decode(&header).unwrap();
                    assert_eq!(header.session_id, sid);
                    let SessionLane::Video(index) = header.lane else {
                        panic!("expected video")
                    };
                    assert!(index < screens && !seen[index as usize]);
                    seen[index as usize] = true;
                    assert_eq!(recv.read_to_end(SIZE).await.unwrap(), payload);
                }
            })
            .await
            .unwrap();
            times.push(sent.elapsed());
        }
        tick.tick().await;
        let mbps = FRAMES as f64 * SIZE as f64 * f64::from(screens) * 8.0
            / start.elapsed().as_secs_f64()
            / 1e6;
        times.sort_unstable();
        println!(
            "{screens} screens, {SIZE} B/frame at 30 fps: {mbps:.2} Mbps payload, p95={} us for all lanes",
            times[FRAMES * 95 / 100].as_micros()
        );
    }
}

/// Runs one frame at a time to measure forwarding latency without a sender backlog.
#[tokio::test(flavor = "multi_thread", worker_threads = 4)]
#[ignore = "run in release mode to measure loopback relay latency"]
async fn relay_video_bench() {
    const WARMUP: usize = 64;
    const SAMPLES: usize = 768;
    let (_broker, cfg) = start().await;
    let (mut host, id) = register(&cfg, None).await;
    let mut controller = connect_signal(&cfg, Role::Controller, None).await.unwrap();
    let sid = ask(&mut controller, 1, id.code, None)
        .await
        .unwrap()
        .session_id;
    assert!(matches!(next(&mut host).await, ServerMsg::Incoming { .. }));

    for size in [16 * 1024, 256 * 1024] {
        let data = vec![0x5a; size];
        let mut times = Vec::with_capacity(SAMPLES);
        for sample in 0..WARMUP + SAMPLES {
            let start = Instant::now();
            let body = timeout(Duration::from_secs(2), async {
                let mut send = open_lane(&host.conn, sid, SessionLane::Video(0))
                    .await
                    .unwrap();
                send.write_all(&data).await.unwrap();
                send.finish().unwrap();
                controller
                    .conn
                    .accept_uni()
                    .await
                    .unwrap()
                    .read_to_end(SessionHeader::LEN + size)
                    .await
                    .unwrap()
            })
            .await
            .unwrap();
            let elapsed = start.elapsed();
            assert_eq!(body.len(), SessionHeader::LEN + size);
            if sample >= WARMUP {
                times.push(elapsed);
            }
        }
        times.sort_unstable();
        println!(
            "{size} B/frame, {SAMPLES} samples: p50={} us, p95={} us",
            times[SAMPLES / 2].as_micros(),
            times[SAMPLES * 95 / 100].as_micros()
        );
    }
}
