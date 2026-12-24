// Keep the same conservative rules as Android's Merge.kt. The authenticated
// snapshot carries alternatives inside a note. No extra note IDs are created.
use serde_json::{json, Value as V};
fn text(v: &V) -> V {
    json!({"title":v["title"],"body":v["body"]})
}
pub fn base(v: &V) -> V {
    if v["deleted"] == true {
        return json!({"deleted":true});
    }
    json!({"title":v["title"],"body":v["body"],"rank":v["rank"].as_i64().unwrap_or_default(),"pinned":v["pinned"],"reviews":reviews(v)})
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
fn reviews(v: &V) -> &[V] {
    v["reviews"]
        .as_array()
        .map(Vec::as_slice)
        .unwrap_or_default()
}
pub fn reconcile(old: &V, incoming: &V, ancestor: &V, stale: bool) -> V {
    if old.is_null() {
        return incoming.clone();
    }
    if incoming["deleted"] == true {
        return if stale || !reviews(old).is_empty() {
            old.clone()
        } else {
            incoming.clone()
        };
    }
    if old["deleted"] == true {
        return incoming.clone();
    }
    if !stale {
        let mut result = incoming.clone();
        if incoming.get("reviews").is_none() && !reviews(old).is_empty() {
            result["reviews"] = old["reviews"].clone()
        }
        return result;
    }
    let mut result = old.clone();
    let mut alternatives = Vec::new();
    for (first, other) in [(old, incoming), (incoming, old)] {
        for r in reviews(first) {
            if reviews(ancestor).contains(r)
                && other.get("reviews").is_some()
                && !reviews(other).contains(r)
            {
                continue;
            }
            if !alternatives.contains(r) {
                alternatives.push(r.clone())
            }
        }
    }
    let mut conflict = false;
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
        if k == "body" || k == "title" {
            conflict = true
        }
    }
    // Preserve both complete texts when even one field cannot be reconciled.
    if conflict {
        for k in ["title", "body"] {
            result[k] = old[k].clone()
        }
        let alt = text(incoming);
        if !alternatives.contains(&alt) {
            alternatives.push(alt)
        }
    }
    alternatives.retain(|v| v != &text(&result));
    result["reviews"] = json!(alternatives);
    result["modified"] = json!(old["modified"]
        .as_u64()
        .unwrap_or(0)
        .max(incoming["modified"].as_u64().unwrap_or(0)));
    result
}

#[test]
fn independent_and_ambiguous_edits() {
    let a = json!({"title":"Plan","body":"a\nb\nc","deleted":false,"reviews":[]});
    let mut b = a.clone();
    let mut c = a.clone();
    b["body"] = json!("A\nb\nc");
    c["body"] = json!("a\nb\nC");
    assert_eq!(reconcile(&b, &c, &a, true)["body"], "A\nb\nC");
    c["body"] = json!("a\nb\nc\nd");
    assert_eq!(reconcile(&b, &c, &a, true)["body"], "A\nb\nc\nd");
    // Pure concurrent appends merge both lines cleanly instead of conflicting.
    let mut app1 = a.clone();
    let mut app2 = a.clone();
    app1["body"] = json!("a\nb\nc\nd");
    app2["body"] = json!("a\nb\nc\ne");
    let appended = reconcile(&app1, &app2, &a, true);
    assert_eq!(appended["body"], "a\nb\nc\ne\nd");
    assert_eq!(appended["reviews"], json!([]));
    c["body"] = json!("B\nb\nc");
    let r = reconcile(&b, &c, &a, true);
    assert_eq!(r["reviews"][0]["body"], c["body"]);
    assert_eq!(reconcile(&r, &c, &a, true), r);
    assert_eq!(reconcile(&b, &json!({"deleted":true}), &a, true), b);
    assert_eq!(reconcile(&json!({"deleted":true}), &c, &a, true), c);
}
