#![allow(deprecated)]
use orbit_core::{Packet, PacketReader};
use orbit_net::{tls, Identity};
use rustls::pki_types::ServerName;
use serde_json::json;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio_rustls::{TlsAcceptor, TlsConnector};

#[tokio::test(flavor = "current_thread")]
async fn mutual_tls_exposes_peer_fingerprints() {
    let server_id = Identity::generate().unwrap();
    let client_id = Identity::generate().unwrap();

    let acceptor = TlsAcceptor::from(tls::server_config(&server_id).unwrap());
    let connector = TlsConnector::from(tls::client_config(&client_id).unwrap());

    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    let server = tokio::spawn(async move {
        let (tcp, _) = listener.accept().await.unwrap();
        let mut stream = acceptor.accept(tcp).await.unwrap();
        let seen = tls::peer_fingerprint(stream.get_ref().1.peer_certificates()).unwrap();
        let packet = Packet::new("orbit.ping", json!({ "hello": "client" }));
        stream.write_all(&packet.encode().unwrap()).await.unwrap();
        stream.shutdown().await.unwrap();
        seen
    });

    let tcp = TcpStream::connect(addr).await.unwrap();
    let name = ServerName::try_from("orbit").unwrap();
    let mut stream = connector.connect(name, tcp).await.unwrap();
    let server_fp = tls::peer_fingerprint(stream.get_ref().1.peer_certificates()).unwrap();

    let mut reader = PacketReader::new();
    let mut buf = [0u8; 1024];
    let packet = loop {
        let n = stream.read(&mut buf).await.unwrap();
        assert!(n > 0, "connection closed before a packet arrived");
        reader.push(&buf[..n]);
        if let Some(packet) = reader.next_packet().unwrap() {
            break packet;
        }
    };

    assert_eq!(packet.kind, "orbit.ping");
    assert_eq!(packet.body["hello"], "client");
    assert_eq!(server_fp, server_id.fingerprint());
    assert_eq!(server.await.unwrap(), client_id.fingerprint());
}

#[tokio::test(flavor = "current_thread")]
async fn client_without_certificate_is_rejected() {
    let server_id = Identity::generate().unwrap();
    let acceptor = TlsAcceptor::from(tls::server_config(&server_id).unwrap());

    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    let server = tokio::spawn(async move {
        let (tcp, _) = listener.accept().await.unwrap();
        acceptor.accept(tcp).await.is_err()
    });

    let anonymous = rustls::ClientConfig::builder_with_provider(std::sync::Arc::new(
        rustls::crypto::ring::default_provider(),
    ))
    .with_protocol_versions(&[&rustls::version::TLS13])
    .unwrap()
    .dangerous()
    .with_custom_certificate_verifier(std::sync::Arc::new(AcceptAll))
    .with_no_client_auth();

    let connector = TlsConnector::from(std::sync::Arc::new(anonymous));
    let tcp = TcpStream::connect(addr).await.unwrap();
    let name = ServerName::try_from("orbit").unwrap();
    if let Ok(mut stream) = connector.connect(name, tcp).await {
        let mut buf = [0u8; 16];
        let _ = stream.read(&mut buf).await;
    }

    assert!(
        server.await.unwrap(),
        "server accepted a client without a certificate"
    );
}

#[derive(Debug)]
struct AcceptAll;

impl rustls::client::danger::ServerCertVerifier for AcceptAll {
    fn verify_server_cert(
        &self,
        _end_entity: &rustls::pki_types::CertificateDer<'_>,
        _intermediates: &[rustls::pki_types::CertificateDer<'_>],
        _server_name: &ServerName<'_>,
        _ocsp_response: &[u8],
        _now: rustls::pki_types::UnixTime,
    ) -> Result<rustls::client::danger::ServerCertVerified, rustls::Error> {
        Ok(rustls::client::danger::ServerCertVerified::assertion())
    }

    fn verify_tls12_signature(
        &self,
        _message: &[u8],
        _cert: &rustls::pki_types::CertificateDer<'_>,
        _dss: &rustls::DigitallySignedStruct,
    ) -> Result<rustls::client::danger::HandshakeSignatureValid, rustls::Error> {
        Ok(rustls::client::danger::HandshakeSignatureValid::assertion())
    }

    fn verify_tls13_signature(
        &self,
        _message: &[u8],
        _cert: &rustls::pki_types::CertificateDer<'_>,
        _dss: &rustls::DigitallySignedStruct,
    ) -> Result<rustls::client::danger::HandshakeSignatureValid, rustls::Error> {
        Ok(rustls::client::danger::HandshakeSignatureValid::assertion())
    }

    fn supported_verify_schemes(&self) -> Vec<rustls::SignatureScheme> {
        rustls::crypto::ring::default_provider()
            .signature_verification_algorithms
            .supported_schemes()
    }
}
