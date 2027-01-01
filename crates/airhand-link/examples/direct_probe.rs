//! CI 用协议级控制端：用固定身份连上被控端，要求“优先直连”，看媒体是否真的切到直连。
//!
//! ```text
//! direct_probe --print-key <私钥 64 位十六进制>
//! direct_probe <服务器 host:port> <控制码> <私钥 64 位十六进制> [秒数]
//! ```
//!
//! `--print-key` 打印这个私钥对应的公钥（十六进制），可以提前写进被控端配置的 `[[paired]]`。
//! 连接时要求 `RoutePolicy::PreferDirect`，收到 `SessionEvent::Stats` 里 `direct = true`（或
//! `route.state = direct`）时打印 `RESULT: direct media path established` 并以 0 退出；
//! 超时没有走到直连则打印 `RESULT: direct media path NOT established` 并以 1 退出。

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use airhand_link::controller::{
    ConnectOptions, ControllerService, Frontend, SessionEvent, SessionUi, UiClosed,
};
use airhand_link::secure::{hex, unhex32, Identity};
use airhand_link::{LinkConfig, ServerState};
use airhand_proto::handshake::RoutePolicy;
use airhand_proto::session::PathState;

#[derive(Default)]
struct Ui {
    direct: AtomicBool,
    last: Mutex<Option<String>>,
}

impl SessionUi for Ui {
    fn packet(&self, _p: Vec<u8>) -> Result<(), UiClosed> {
        // 只是看路有没有通，不确认画面。
        Ok(())
    }

    fn event(&self, e: SessionEvent) -> Result<(), UiClosed> {
        match &e {
            SessionEvent::Hello { hostname, os, .. } => {
                println!("hello from {hostname} ({os})");
            }
            SessionEvent::Stats { direct, route, .. } => {
                let line = format!(
                    "state={:?} direct={direct} round={} relay_ms={:?} direct_ms={:?} family={:?}",
                    route.state, route.round, route.relay_ms, route.direct_ms, route.family
                );
                let mut last = self.last.lock().unwrap();
                if last.as_deref() != Some(line.as_str()) {
                    println!("route: {line}");
                    *last = Some(line);
                }
                if *direct || route.state == PathState::Direct {
                    self.direct.store(true, Ordering::Relaxed);
                }
            }
            _ => {
                if let Ok(s) = serde_json::to_string(&e) {
                    println!("event: {s}");
                }
            }
        }
        Ok(())
    }
}

fn key(s: &str) -> Identity {
    let private = unhex32(s).expect("private key must be 64 hex digits");
    Identity::from_private(private)
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    if args.first().map(String::as_str) == Some("--print-key") {
        let id = key(args.get(1).expect("usage: direct_probe --print-key <private key hex>"));
        println!("{}", hex(id.public()));
        return;
    }
    let server = args
        .first()
        .cloned()
        .expect("usage: direct_probe <server> <code> <private key hex> [seconds]");
    let code = args
        .get(1)
        .cloned()
        .expect("usage: direct_probe <server> <code> <private key hex> [seconds]");
    let id = key(args.get(2).expect("missing private key hex"));
    let secs: u64 = args.get(3).and_then(|s| s.parse().ok()).unwrap_or(25);
    println!("controller public key: {}", hex(id.public()));

    let rt = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .expect("tokio runtime");
    let cfg = Arc::new(LinkConfig::new(server, "", "ci-direct-probe", "windows").expect("link config"));
    let state: Arc<Mutex<Option<ServerState>>> = Arc::new(Mutex::new(None));
    let notify = Arc::new(tokio::sync::Notify::new());
    let (s2, n2) = (state.clone(), notify.clone());
    let svc = Arc::new(ControllerService::start(
        cfg,
        rt.handle().clone(),
        Arc::new(move |s: ServerState| {
            *s2.lock().unwrap() = Some(s);
            n2.notify_one();
        }),
        Arc::new(|_code: u32| {}),
        id,
    ));
    rt.block_on(async {
        loop {
            if matches!(*state.lock().unwrap(), Some(ServerState::Connected)) {
                break;
            }
            let _ = tokio::time::timeout(Duration::from_secs(15), notify.notified()).await;
            if state.lock().unwrap().is_none() {
                eprintln!("no server state after 15 s");
                std::process::exit(2);
            }
        }
    });
    println!("relay connected");

    let ui = Arc::new(Ui::default());
    let info = match rt.block_on(svc.connect(
        &code,
        ConnectOptions {
            route: RoutePolicy::PreferDirect,
            ..Default::default()
        },
        ui.clone(),
        Frontend::Browser,
    )) {
        Ok(info) => info,
        Err(p) => {
            eprintln!("connect failed: {p}");
            std::process::exit(2);
        }
    };
    println!("session {}: {} ({})", info.sid, info.host_name, info.host_os);

    let start = Instant::now();
    let ok = rt.block_on(async {
        loop {
            if ui.direct.load(Ordering::Relaxed) {
                return true;
            }
            if start.elapsed() >= Duration::from_secs(secs) {
                return false;
            }
            tokio::time::sleep(Duration::from_millis(100)).await;
        }
    });
    if ok {
        println!(
            "RESULT: direct media path established after {} ms",
            start.elapsed().as_millis()
        );
    } else {
        println!("RESULT: direct media path NOT established within {secs}s");
    }
    let _ = svc.disconnect(info.sid);
    rt.block_on(async { tokio::time::sleep(Duration::from_millis(300)).await });
    if !ok {
        std::process::exit(1);
    }
}
