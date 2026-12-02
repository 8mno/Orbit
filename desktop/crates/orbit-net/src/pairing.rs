use std::fmt::Write as _;

use sha2::{Digest, Sha256};

/// Short code both devices display during pairing so the user can confirm that they are
/// talking to each other and not to someone in between.
///
/// Derived from the two certificate fingerprints (lowercase hex), order-independent, e.g. `DE95-0E1C`.
pub fn verification_code(fingerprint_a: &str, fingerprint_b: &str) -> String {
    let (low, high) = if fingerprint_a <= fingerprint_b {
        (fingerprint_a, fingerprint_b)
    } else {
        (fingerprint_b, fingerprint_a)
    };
    let digest = Sha256::digest(format!("orbit-pair-v1:{low}:{high}").as_bytes());
    let mut code = String::with_capacity(9);
    for (i, byte) in digest[..4].iter().enumerate() {
        if i == 2 {
            code.push('-');
        }
        let _ = write!(code, "{byte:02X}");
    }
    code
}

#[cfg(test)]
mod tests {
    use super::verification_code;

    #[test]
    fn known_vector() {
        let a = "aa".repeat(32);
        let b = "bb".repeat(32);
        assert_eq!(verification_code(&a, &b), "DE95-0E1C");
    }

    #[test]
    fn order_independent() {
        let a = "01".repeat(32);
        let b = "fe".repeat(32);
        assert_eq!(verification_code(&a, &b), verification_code(&b, &a));
    }

    #[test]
    fn different_peers_give_different_codes() {
        let a = "01".repeat(32);
        assert_ne!(
            verification_code(&a, &"02".repeat(32)),
            verification_code(&a, &"03".repeat(32))
        );
    }
}
