use std::fs;
use std::net::SocketAddr;
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Duration;

use orbit_core::{Packet, PacketReader, PendingPairing};
use orbit_net::pairing::verification_code;
use orbit_net::{tls, Identity, TrustStore};
use orbitd::{handle_peer, State};
use rustls::pki_types::ServerName;
use serde_json::{json, Value};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::time::{sleep, timeout};
use tokio_rustls::client::TlsStream;
use tokio_rustls::{TlsAcceptor, TlsConnector};

fn temp_dir(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("orbitd-test-{}-{name}", std::process::id()));
    let _ = fs::remove_dir_all(&dir);
    dir
}

async fn start(name: &str) -> (Arc<State>, SocketAddr, PathBuf) {
    let dir = temp_dir(name);
    let identity = Identity::generate().unwrap();
    let trust = TrustStore::load(dir.join("trusted.json")).unwrap();
    let state = Arc::new(State::new(identity, "desktop".to_string(), 0, trust));
    let acceptor = TlsAcceptor::from(tls::server_config(&state.identity).unwrap());
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    let shared = state.clone();
    tokio::spawn(async move {
        loop {
            let (tcp, _) = listener.accept().await.unwrap();
            let state = shared.clone();
            let acceptor = acceptor.clone();
            tokio::spawn(async move {
                let _ = handle_peer(state, acceptor, tcp).await;
            });
        }
    });
    (state, addr, dir)
}

struct Phone {
    stream: TlsStream<TcpStream>,
    reader: PacketReader,
}

impl Phone {
    /// Connects and returns the phone together with the desktop's identity packet.
    async fn connect(addr: SocketAddr, identity: &Identity) -> (Phone, Packet) {
        let connector = TlsConnector::from(tls::client_config(identity).unwrap());
        let tcp = TcpStream::connect(addr).await.unwrap();
        let stream = connector
            .connect(ServerName::try_from("orbit").unwrap(), tcp)
            .await
            .unwrap();
        let mut phone = Phone {
            stream,
            reader: PacketReader::new(),
        };
        let hello = phone.recv().await;
        (phone, hello)
    }

    async fn send(&mut self, kind: &str, body: Value) {
        let packet = Packet::new(kind, body);
        self.stream
            .write_all(&packet.encode().unwrap())
            .await
            .unwrap();
        self.stream.flush().await.unwrap();
    }

    async fn recv(&mut self) -> Packet {
        self.try_recv(Duration::from_secs(5))
            .await
            .expect("timed out waiting for a packet")
    }

    async fn try_recv(&mut self, wait: Duration) -> Option<Packet> {
        let mut buf = [0u8; 1024];
        timeout(wait, async {
            loop {
                if let Some(packet) = self.reader.next_packet().unwrap() {
                    return packet;
                }
                let n = self.stream.read(&mut buf).await.expect("connection error");
                assert!(n > 0, "connection closed");
                self.reader.push(&buf[..n]);
            }
        })
        .await
        .ok()
    }

    /// True once the server has closed the connection.
    async fn is_closed(&mut self) -> bool {
        let mut buf = [0u8; 64];
        match timeout(Duration::from_secs(5), self.stream.read(&mut buf)).await {
            Ok(Ok(0)) | Ok(Err(_)) => true,
            Ok(Ok(_)) | Err(_) => false,
        }
    }
}

async fn wait_pending(state: &State) -> PendingPairing {
    for _ in 0..100 {
        if let Some(pending) = state.pending_info() {
            return pending;
        }
        sleep(Duration::from_millis(20)).await;
    }
    panic!("no pairing request became pending");
}

#[tokio::test(flavor = "current_thread")]
async fn pairing_then_reconnect_then_unpair() {
    let (state, addr, dir) = start("flow").await;
    let phone_id = Identity::generate().unwrap();

    let (mut phone, hello) = Phone::connect(addr, &phone_id).await;
    assert_eq!(hello.kind, "orbit.identity");
    assert_eq!(hello.body["paired"], false);
    assert_eq!(hello.body["deviceId"], state.identity.device_id().as_str());

    phone.send("orbit.ping", json!({})).await;
    assert!(
        phone.try_recv(Duration::from_millis(300)).await.is_none(),
        "unpaired ping was answered"
    );

    phone
        .send(
            "orbit.pair",
            json!({ "action": "request", "deviceName": "Test phone" }),
        )
        .await;
    let pending = wait_pending(&state).await;
    assert_eq!(
        pending.code,
        verification_code(&state.identity.fingerprint(), &phone_id.fingerprint())
    );
    assert_eq!(pending.device_name, "Test phone");

    state.decide(true).unwrap();
    let answer = phone.recv().await;
    assert_eq!(answer.kind, "orbit.pair");
    assert_eq!(answer.body["action"], "accept");
    assert!(
        !state.is_trusted(&phone_id.fingerprint()),
        "trusted before the phone accepted"
    );

    phone
        .send("orbit.pair", json!({ "action": "accept" }))
        .await;
    let status_packet = phone.recv().await;
    assert_eq!(status_packet.kind, "orbit.device.status");
    assert_eq!(status_packet.body["deviceId"], state.identity.device_id());

    phone.send("orbit.ping", json!({ "n": 1 })).await;
    let pong = phone.recv().await;
    assert_eq!(pong.kind, "orbit.ping");
    assert_eq!(pong.body["n"], 1);
    assert!(state.is_trusted(&phone_id.fingerprint()));
    assert!(state.pending_info().is_none());

    state
        .send_to_device(
            &phone_id.device_id(),
            Packet::new("orbit.ping", json!({ "fromDesktop": true })),
        )
        .await
        .unwrap();
    let desktop_packet = phone.recv().await;
    assert_eq!(desktop_packet.kind, "orbit.ping");
    assert_eq!(desktop_packet.body["fromDesktop"], true);

    let saved = TrustStore::load(dir.join("trusted.json")).unwrap();
    assert!(saved.is_trusted(&phone_id.fingerprint()));
    drop(phone);

    let (mut again, hello) = Phone::connect(addr, &phone_id).await;
    assert_eq!(hello.body["paired"], true);
    let status_packet = again.recv().await;
    assert_eq!(status_packet.kind, "orbit.device.status");
    again.send("orbit.ping", json!({ "n": 2 })).await;
    assert_eq!(again.recv().await.body["n"], 2);
    drop(again);

    assert!(state.unpair(&phone_id.device_id()).unwrap());
    let (_third, hello) = Phone::connect(addr, &phone_id).await;
    assert_eq!(hello.body["paired"], false);
    let _ = fs::remove_dir_all(&dir);
}

#[tokio::test(flavor = "current_thread")]
async fn desktop_rejection_closes_the_connection() {
    let (state, addr, dir) = start("desktop-reject").await;
    let phone_id = Identity::generate().unwrap();
    let (mut phone, _) = Phone::connect(addr, &phone_id).await;

    phone
        .send(
            "orbit.pair",
            json!({ "action": "request", "deviceName": "Phone" }),
        )
        .await;
    wait_pending(&state).await;
    state.decide(false).unwrap();

    let answer = phone.recv().await;
    assert_eq!(answer.body["action"], "reject");
    assert!(phone.is_closed().await);
    assert!(!state.is_trusted(&phone_id.fingerprint()));
    let _ = fs::remove_dir_all(&dir);
}

#[tokio::test(flavor = "current_thread")]
async fn phone_rejection_pairs_nothing_and_frees_the_slot() {
    let (state, addr, dir) = start("phone-reject").await;
    let phone_id = Identity::generate().unwrap();
    let (mut phone, _) = Phone::connect(addr, &phone_id).await;

    phone
        .send(
            "orbit.pair",
            json!({ "action": "request", "deviceName": "Phone" }),
        )
        .await;
    wait_pending(&state).await;
    state.decide(true).unwrap();
    assert_eq!(phone.recv().await.body["action"], "accept");
    phone
        .send("orbit.pair", json!({ "action": "reject" }))
        .await;

    assert!(phone.is_closed().await);
    assert!(!state.is_trusted(&phone_id.fingerprint()));
    assert!(state.pending_info().is_none());
    let _ = fs::remove_dir_all(&dir);
}

#[tokio::test(flavor = "current_thread")]
async fn second_request_is_refused_while_one_is_pending() {
    let (state, addr, dir) = start("busy").await;
    let first_id = Identity::generate().unwrap();
    let second_id = Identity::generate().unwrap();

    let (mut first, _) = Phone::connect(addr, &first_id).await;
    first
        .send(
            "orbit.pair",
            json!({ "action": "request", "deviceName": "First" }),
        )
        .await;
    wait_pending(&state).await;

    let (mut second, _) = Phone::connect(addr, &second_id).await;
    second
        .send(
            "orbit.pair",
            json!({ "action": "request", "deviceName": "Second" }),
        )
        .await;
    assert_eq!(second.recv().await.body["action"], "reject");
    assert_eq!(state.pending_info().unwrap().device_name, "First");
    let _ = fs::remove_dir_all(&dir);
}

#[tokio::test(flavor = "current_thread")]
async fn decide_without_a_request_is_an_error() {
    let (state, _addr, dir) = start("no-request").await;
    assert!(state.decide(true).is_err());
    let _ = fs::remove_dir_all(&dir);
}
