// Seamless, Google Keep-style merge: independent edits and concurrent appends
// merge automatically at the line level; true same-line ties resolve cleanly
// via deterministic Last-Write-Wins (modified timestamp) with zero conflict popups.
use serde_json::{json, Value as V};
pub fn base(v: &V) -> V {
    if v["deleted"] == true {
        return json!({"deleted":true});
    }
    json!({"title":v["title"],"body":v["body"],"rank":v["rank"].as_i64().unwrap_or_default(),"pinned":v["pinned"],"reviews":[]})
}
fn span<'a>(a: &[&str], b: &[&'a str]) -> (usize, usize, Vec<&'a str>) {
    let start = a.iter().zip(b).take_while(|(x, y)| x == y).count();
    let max_suffix = a.len().min(b.len()) - start;
    let suffix = a[start..]
        .iter()
        .rev()
        .zip(b[start..].iter().rev())
        .take(max_suffix)
        .take_while(|(x, y)| x == y)
        .count();
    (start, a.len() - suffix, b[start..b.len() - suffix].to_vec())
}
fn lines(a: &str, b: &str, c: &str) -> Option<String> {
    let norm = |s: &str| s.replace("\r\n", "\n");
    let (an, bn, cn) = (norm(a), norm(b), norm(c));
    let mut original: Vec<_> = an.split('\n').collect();
    let left: Vec<_> = bn.split('\n').collect();
    let right: Vec<_> = cn.split('\n').collect();
    if original.len() == left.len() && left.len() == right.len() {
        let mut result = Vec::new();
        for ((o, l), r) in original.iter().zip(&left).zip(&right) {
            result.push(if l == o || l == r {
                *r
            } else if r == o {
                *l
            } else {
                return None;
            })
        }
        return Some(result.join("\n"));
    }
    let mut edits = [span(&original, &left), span(&original, &right)];
    edits.sort_by_key(|e| e.0);
    if edits[0].0 == edits[1].0 {
        // Two pure insertions at the exact same boundary (e.g. both devices append new list items).
        if edits[0].0 == edits[0].1 && edits[1].0 == edits[1].1 {
            if edits[0].2 == edits[1].2 {
                original.splice(edits[0].0..edits[0].0, edits[0].2.clone());
                return Some(original.join("\n"));
            }
            let mut combined = edits[0].2.clone();
            combined.extend(edits[1].2.iter().copied());
            original.splice(edits[0].0..edits[0].0, combined);
            return Some(original.join("\n"));
        }
        return None;
    }
    if edits[0].1 > edits[1].0 {
        return None;
    }
    for (s, e, rows) in edits.into_iter().rev() {
        original.splice(s..e, rows);
    }
    Some(original.join("\n"))
}
pub fn fingerprint(v: &V) -> Option<(String, String, u64)> {
    if v["deleted"] == true {
        return None;
    }
    let title = v["title"].as_str().unwrap_or("").trim().to_owned();
    let body = v["body"].as_str().unwrap_or("").replace("\r\n", "\n").trim().to_owned();
    let created = v["created"].as_u64().unwrap_or(0);
    if title.is_empty() && body.is_empty() {
        return None;
    }
    Some((title, body, created))
}
pub fn reconcile(old: &V, incoming: &V, ancestor: &V, stale: bool) -> V {
    if old.is_null() {
        let mut r = incoming.clone();
        r["reviews"] = json!([]);
        return r;
    }
    let old_mod = old["modified"].as_u64().or_else(|| old["created"].as_u64()).unwrap_or(0);
    let inc_mod = incoming["modified"].as_u64().or_else(|| incoming["created"].as_u64()).unwrap_or(0);
    let incoming_newer = inc_mod > old_mod
        || (inc_mod == old_mod
            && incoming["body"].as_str().unwrap_or("") > old["body"].as_str().unwrap_or(""));

    if incoming["deleted"] == true {
        // Respect deletion unless the other device actively edited the note more recently.
        return if stale && !incoming_newer {
            old.clone()
        } else {
            let mut r = incoming.clone();
            r["reviews"] = json!([]);
            r
        };
    }
    if old["deleted"] == true {
        // Restore only if the incoming edit is newer than the deletion.
        return if stale && !incoming_newer {
            old.clone()
        } else {
            let mut r = incoming.clone();
            r["reviews"] = json!([]);
            r
        };
    }
    if !stale {
        let mut result = incoming.clone();
        result["reviews"] = json!([]);
        return result;
    }
    let mut result = old.clone();
    for k in ["title", "body", "pinned", "rank"] {
        if incoming[k] == old[k] || incoming[k] == ancestor[k] || incoming[k].is_null() {
            continue;
        }
        if old[k] == ancestor[k] {
            result[k] = incoming[k].clone();
            continue;
        }
        if k == "body" {
            if let (Some(a), Some(b), Some(c)) =
                (ancestor[k].as_str(), incoming[k].as_str(), old[k].as_str())
            {
                if let Some(m) = lines(a, b, c) {
                    result[k] = json!(m);
                    continue;
                }
            }
        }
        // True same-line / same-field concurrent edit: pick the newer edit seamlessly.
        if incoming_newer {
            result[k] = incoming[k].clone();
        }
    }
    result["reviews"] = json!([]);
    result["modified"] = json!(old_mod.max(inc_mod));
    result
}

#[test]
fn independent_and_ambiguous_edits() {
    let a = json!({"title":"Plan","body":"a\nb\nc","deleted":false,"modified":100,"reviews":[]});
    let mut b = a.clone();
    let mut c = a.clone();
    b["body"] = json!("A\nb\nc");
    b["modified"] = json!(200);
    c["body"] = json!("a\nb\nC");
    c["modified"] = json!(250);
    assert_eq!(reconcile(&b, &c, &a, true)["body"], "A\nb\nC");
    c["body"] = json!("a\nb\nc\nd");
    assert_eq!(reconcile(&b, &c, &a, true)["body"], "A\nb\nc\nd");
    // Pure concurrent appends merge both lines cleanly.
    let mut app1 = a.clone();
    let mut app2 = a.clone();
    app1["body"] = json!("a\nb\nc\nd");
    app2["body"] = json!("a\nb\nc\ne");
    let appended = reconcile(&app1, &app2, &a, true);
    assert_eq!(appended["body"], "a\nb\nc\ne\nd");
    assert_eq!(appended["reviews"], json!([]));
    // Same-line edit resolves seamlessly to the newer timestamp with zero review popups.
    c["body"] = json!("B\nb\nc");
    c["modified"] = json!(300);
    let r = reconcile(&b, &c, &a, true);
    assert_eq!(r["body"], "B\nb\nc");
    assert_eq!(r["reviews"], json!([]));
    // Older stale delete does not wipe a newer edit.
    assert_eq!(reconcile(&b, &json!({"deleted":true,"modified":150}), &a, true), b);
    // Newer edit restores over an older delete.
    assert_eq!(reconcile(&json!({"deleted":true,"modified":150}), &c, &a, true)["body"], "B\nb\nc");
}
