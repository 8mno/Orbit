//! Mutex helper that survives a panic in another thread.

use std::sync::{Mutex, MutexGuard};

pub trait LockExt<T> {
    /// Locks the mutex. If another thread panicked while holding it, the data is still returned
    /// instead of panicking again, so one failure does not take the whole daemon down.
    fn locked(&self) -> MutexGuard<'_, T>;
}

impl<T> LockExt<T> for Mutex<T> {
    fn locked(&self) -> MutexGuard<'_, T> {
        self.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::Arc;

    #[test]
    fn locked_survives_a_poisoned_mutex() {
        let mutex = Arc::new(Mutex::new(5));
        let clone = Arc::clone(&mutex);
        let _ = std::thread::spawn(move || {
            let _guard = clone.locked();
            panic!("poison the lock");
        })
        .join();
        assert!(mutex.lock().is_err());
        assert_eq!(*mutex.locked(), 5);
    }
}
