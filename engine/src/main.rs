//! Storage junk engine. No dependencies.
//! `engine scan <root>` prints `category<TAB>bytes<TAB>path`.
//! `engine delete <root>` reads `category<TAB>path` lines and prints `items<TAB>bytes`.
use std::collections::HashSet;
use std::fs::{self, File, Metadata};
use std::io::{self, BufRead, Read, Seek, SeekFrom};
use std::path::{Component, Path};
use std::time::{Duration, SystemTime};

const DAY: u64 = 86_400;
const BIG: u64 = 100 * 1024 * 1024;

fn older(m: &Metadata, days: u64) -> bool {
    m.modified().ok()
        .and_then(|t| SystemTime::now().duration_since(t).ok())
        .map_or(false, |d| d > Duration::from_secs(days * DAY))
}

fn bytes_at(path: &Path, from_end: bool, n: u64) -> Option<Vec<u8>> {
    let mut f = File::open(path).ok()?;
    let len = f.metadata().ok()?.len();
    if from_end {
        f.seek(SeekFrom::Start(len.saturating_sub(n))).ok()?;
    }
    let mut buf = Vec::new();
    f.take(n).read_to_end(&mut buf).ok()?;
    Some(buf)
}

/// Header and trailer checks only. An unreadable file is never called corrupt.
fn corrupt(path: &Path, name: &str) -> bool {
    let ext = name.rsplit('.').next().unwrap_or("").to_ascii_lowercase();
    let head = |n| bytes_at(path, false, n);
    let tail = |n| bytes_at(path, true, n);
    match ext.as_str() {
        "jpg" | "jpeg" => head(3).map_or(false, |h| h != [0xff, 0xd8, 0xff]),
        "png" => head(8).map_or(false, |h| h != b"\x89PNG\r\n\x1a\n")
            || tail(8).map_or(false, |t| t != b"IEND\xae\x42\x60\x82"),
        "mp4" | "mov" | "m4a" | "3gp" => head(8).map_or(false, |h| h.len() < 8 || &h[4..8] != b"ftyp"),
        "zip" | "apk" => tail(70_000).map_or(false, |t| !t.windows(4).any(|w| w == b"PK\x05\x06")),
        _ => false,
    }
}

fn size_of(path: &Path) -> u64 {
    let Ok(m) = fs::symlink_metadata(path) else { return 0 };
    if !m.is_dir() {
        return m.len();
    }
    fs::read_dir(path).map_or(0, |d| d.flatten().map(|e| size_of(&e.path())).sum())
}

/// Which junk category a file belongs to, if any.
fn file_category(path: &Path, name: &str, m: &Metadata, in_trash: bool) -> Option<&'static str> {
    let lower = name.to_ascii_lowercase();
    let partial = [".tmp", ".temp", ".part", ".crdownload"].iter().any(|s| lower.ends_with(s));
    if (in_trash || name.starts_with(".trashed-")) && older(m, 7) {
        Some("trash")
    } else if partial && older(m, 2) {
        Some("tmp")
    } else if m.len() == 0 {
        (!name.starts_with('.')).then_some("emptyfile")
    } else if corrupt(path, name) {
        Some("corrupt")
    } else if m.len() >= BIG {
        Some("big")
    } else {
        None
    }
}

fn walk(dir: &Path, depth: usize, in_trash: bool, hidden: bool, out: &mut Vec<(&'static str, u64, String)>) {
    let Ok(entries) = fs::read_dir(dir) else { return };
    for e in entries.flatten() {
        let path = e.path();
        let name = e.file_name().to_string_lossy().into_owned();
        let Ok(m) = fs::symlink_metadata(&path) else { continue };
        let Some(text) = path.to_str().filter(|p| !p.contains(['\n', '\t'])) else { continue };
        if m.is_dir() {
            if depth == 0 && name == "Android" {
                continue;
            }
            if name == ".thumbnails" {
                out.push(("thumb", size_of(&path), text.to_string()));
                continue;
            }
            let empty = fs::read_dir(&path).map_or(false, |mut d| d.next().is_none());
            if empty && depth > 0 && !hidden && !name.starts_with('.') {
                out.push(("emptydir", 0, text.to_string()));
            } else if depth < 40 {
                walk(&path, depth + 1, in_trash || name == ".Trash", hidden || name.starts_with('.'), out);
            }
        } else if m.is_file() {
            if let Some(c) = file_category(&path, &name, &m, in_trash) {
                out.push((c, m.len(), text.to_string()));
            }
        }
    }
}

fn scan(root: &Path) -> Vec<(&'static str, u64, String)> {
    let mut out = Vec::new();
    walk(root, 0, false, false, &mut out);
    out
}

/// True when `path` is strictly inside `root` with no `..` and no symlink on the way.
fn inside(root: &Path, path: &Path) -> bool {
    let Ok(rest) = path.strip_prefix(root) else { return false };
    let mut current = root.to_path_buf();
    let mut parts = 0;
    for c in rest.components() {
        let Component::Normal(part) = c else { return false };
        current.push(part);
        parts += 1;
        match fs::symlink_metadata(&current) {
            Ok(m) if !m.file_type().is_symlink() => {}
            _ => return false,
        }
    }
    parts > 0
}

fn delete(root: &Path, category: &str, path: &Path) -> Option<u64> {
    if !inside(root, path) {
        return None;
    }
    let size = size_of(path);
    let is_dir = path.is_dir();
    let ok = match category {
        "thumb" => is_dir && path.file_name()? == ".thumbnails" && fs::remove_dir_all(path).is_ok(),
        // remove_dir only succeeds while the folder is still empty
        "emptydir" => fs::remove_dir(path).is_ok(),
        "tmp" | "trash" | "emptyfile" | "corrupt" | "big" => !is_dir && fs::remove_file(path).is_ok(),
        _ => false,
    };
    ok.then_some(size)
}

/// Empties one cache folder. Symlinks are removed, never followed.
fn empty_dir(dir: &Path) -> u64 {
    if !fs::symlink_metadata(dir).map_or(false, |m| m.is_dir()) {
        return 0;
    }
    let mut freed = 0;
    for e in fs::read_dir(dir).into_iter().flatten().flatten() {
        let path = e.path();
        let size = size_of(&path);
        let ok = if e.file_type().map_or(false, |t| t.is_dir()) {
            fs::remove_dir_all(&path).is_ok()
        } else {
            fs::remove_file(&path).is_ok()
        };
        if ok {
            freed += size;
        }
    }
    freed
}

fn subdirs(dir: &Path) -> Vec<(String, std::path::PathBuf)> {
    fs::read_dir(dir).into_iter().flatten().flatten()
        .filter(|e| e.file_type().map_or(false, |t| t.is_dir()))
        .map(|e| (e.file_name().to_string_lossy().into_owned(), e.path()))
        .collect()
}

/// Wipes app caches under `data`. `kinds` holds a (cache), c (code_cache), e (external).
/// Returns (apps, bytes). Packages in `keep` are never touched.
fn clean_caches(data: &Path, kinds: &str, keep: &HashSet<String>) -> (usize, u64) {
    let mut bases = vec![data.join("data")];
    bases.extend(subdirs(&data.join("user")).into_iter().filter(|u| u.0 != "0").map(|u| u.1));
    bases.extend(subdirs(&data.join("user_de")).into_iter().map(|u| u.1));
    let mut targets = Vec::new();
    for base in bases {
        for (pkg, dir) in subdirs(&base) {
            if kinds.contains('a') {
                targets.push((pkg.clone(), dir.join("cache")));
            }
            if kinds.contains('c') {
                targets.push((pkg.clone(), dir.join("code_cache")));
            }
        }
    }
    if kinds.contains('e') {
        for (_, user) in subdirs(&data.join("media")) {
            for (pkg, dir) in subdirs(&user.join("Android/data")) {
                targets.push((pkg, dir.join("cache")));
            }
        }
    }
    let mut apps = HashSet::new();
    let mut bytes = 0;
    for (pkg, dir) in targets {
        if !keep.contains(&pkg) {
            let freed = empty_dir(&dir);
            if freed > 0 {
                bytes += freed;
                apps.insert(pkg);
            }
        }
    }
    (apps.len(), bytes)
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() == 4 && args[1] == "cache" {
        let keep: HashSet<String> = io::stdin().lock().lines().map_while(Result::ok).collect();
        // an unreadable data folder means we lack root; say so instead of "0 cleaned"
        if fs::read_dir(Path::new(&args[2]).join("data")).is_err() {
            eprintln!("cannot read app data, root access is needed");
            std::process::exit(1);
        }
        let (apps, bytes) = clean_caches(Path::new(&args[2]), &args[3], &keep);
        println!("{apps}\t{bytes}");
        return;
    }
    if args.len() != 3 || !Path::new(&args[2]).is_dir() {
        eprintln!("usage: engine scan|delete <root>");
        std::process::exit(2);
    }
    let root = Path::new(&args[2]);
    if fs::read_dir(root).is_err() {
        eprintln!("cannot read storage");
        std::process::exit(1);
    }
    match args[1].as_str() {
        "scan" => scan(root).iter().for_each(|(c, s, p)| println!("{c}\t{s}\t{p}")),
        "delete" => {
            let (mut n, mut bytes) = (0u64, 0u64);
            for line in io::stdin().lock().lines().map_while(Result::ok) {
                if let Some((c, p)) = line.split_once('\t') {
                    if let Some(size) = delete(root, c, Path::new(p)) {
                        n += 1;
                        bytes += size;
                    }
                }
            }
            println!("{n}\t{bytes}");
        }
        _ => std::process::exit(2),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::os::unix::fs::symlink;

    #[test]
    fn caches_skip_kept_apps_and_links() {
        let base = std::env::temp_dir().join(format!("engine-cache-{}", std::process::id()));
        let _ = fs::remove_dir_all(&base);
        for f in ["data/a/cache/f", "data/a/databases/db", "data/keep/cache/f", "media/0/Android/data/a/cache/e", "safe/s"] {
            fs::create_dir_all(base.join(f).parent().unwrap()).unwrap();
            fs::write(base.join(f), "12345").unwrap();
        }
        symlink(base.join("safe"), base.join("data/a/cache/link")).unwrap();
        fs::create_dir_all(base.join("data/b")).unwrap();
        symlink(base.join("safe"), base.join("data/b/cache")).unwrap();
        let keep = HashSet::from(["keep".to_string()]);
        let (apps, bytes) = clean_caches(&base, "ace", &keep);
        assert_eq!(apps, 1);
        assert!(bytes >= 10);
        assert!(!base.join("data/a/cache/f").exists() && !base.join("media/0/Android/data/a/cache/e").exists());
        for f in ["data/a/databases/db", "data/keep/cache/f", "safe/s"] {
            assert!(base.join(f).exists(), "{f}");
        }
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn scan_and_delete_stay_safe() {
        let base = std::env::temp_dir().join(format!("engine-test-{}", std::process::id()));
        let _ = fs::remove_dir_all(&base);
        let root = base.join("sd");
        for d in ["DCIM/.thumbnails", "x/empty", "Android/data/a", "Download"] {
            fs::create_dir_all(root.join(d)).unwrap();
        }
        fs::write(root.join("DCIM/.thumbnails/t"), "thumb").unwrap();
        fs::write(root.join("DCIM/bad.jpg"), "not a jpeg").unwrap();
        fs::write(root.join("Download/note.txt"), "keep me").unwrap();
        fs::write(root.join("Android/data/a/z"), "").unwrap();
        let old = root.join("Download/old.part");
        fs::write(&old, "half").unwrap();
        File::options().write(true).open(&old).unwrap().set_modified(SystemTime::UNIX_EPOCH).unwrap();
        fs::write(base.join("outside"), "secret").unwrap();
        symlink(&base, root.join("Download/link")).unwrap();

        let found: Vec<_> = scan(&root).iter().map(|x| x.0).collect();
        for c in ["thumb", "tmp", "emptydir", "corrupt"] {
            assert!(found.contains(&c), "missing {c}");
        }
        assert_eq!(found.len(), 4);
        assert!(delete(&root, "tmp", &root.join("Download/link/outside")).is_none());
        assert!(delete(&root, "tmp", &root.join("../outside")).is_none());
        assert!(delete(&root, "thumb", &root.join("Download")).is_none());
        assert!(delete(&root, "tmp", &old).is_some());
        assert!(delete(&root, "emptydir", &root.join("x/empty")).is_some());
        assert!(base.join("outside").exists() && root.join("Download/note.txt").exists());
        fs::remove_dir_all(&base).unwrap();
    }
}
