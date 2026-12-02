use std::fs;
use std::path::PathBuf;

use orbit_core::PairedDevice;
use orbit_net::{Identity, TrustStore};

fn temp_dir(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("orbit-test-{}-{name}", std::process::id()));
    let _ = fs::remove_dir_all(&dir);
    dir
}

#[test]
fn identity_is_created_once_and_reloaded() {
    let dir = temp_dir("identity");
    let first = Identity::load_or_create(&dir).unwrap();
    let second = Identity::load_or_create(&dir).unwrap();
    assert_eq!(first.fingerprint(), second.fingerprint());
    assert_eq!(first.fingerprint().len(), 64);
    assert_eq!(first.device_id().len(), 32);
    assert!(first.fingerprint().starts_with(&first.device_id()));
    let _ = fs::remove_dir_all(&dir);
}

#[test]
fn generated_identities_differ() {
    let a = Identity::generate().unwrap();
    let b = Identity::generate().unwrap();
    assert_ne!(a.fingerprint(), b.fingerprint());
}

#[cfg(unix)]
#[test]
fn private_key_file_is_owner_only() {
    use std::os::unix::fs::PermissionsExt;

    let dir = temp_dir("perms");
    Identity::load_or_create(&dir).unwrap();
    let mode = fs::metadata(dir.join("identity-key.der"))
        .unwrap()
        .permissions()
        .mode();
    assert_eq!(mode & 0o777, 0o600);
    let _ = fs::remove_dir_all(&dir);
}

fn device(id: &str, fp: &str) -> PairedDevice {
    PairedDevice {
        device_id: id.to_string(),
        name: format!("phone {id}"),
        fingerprint: fp.to_string(),
    }
}

#[test]
fn trust_store_roundtrip() {
    let dir = temp_dir("trust");
    let path = dir.join("trusted.json");

    let mut store = TrustStore::load(&path).unwrap();
    assert!(store.devices().is_empty());
    assert!(!store.is_trusted("aa"));

    store.add(device("one", "aa"));
    store.add(device("two", "bb"));
    store.save().unwrap();

    let mut store = TrustStore::load(&path).unwrap();
    assert!(store.is_trusted("aa"));
    assert!(store.is_trusted("bb"));
    assert!(!store.is_trusted("cc"));

    store.add(device("one", "aa2"));
    assert!(!store.is_trusted("aa"));
    assert!(store.is_trusted("aa2"));
    assert_eq!(store.devices().len(), 2);

    assert!(store.remove("two"));
    assert!(!store.remove("two"));
    assert_eq!(store.devices().len(), 1);
    let _ = fs::remove_dir_all(&dir);
}
