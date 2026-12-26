"""Summary, JUnit XML and Markdown reports for one run."""
import collections
import json
import os
import xml.etree.ElementTree as ET

ORDER = ("pass", "fail", "error", "skip")


def summarize(results):
    counts = collections.Counter(r["verdict"] for r in results)
    flaky = [r["id"] for r in results if r.get("flaky_pass")]
    reasons = collections.Counter()
    for r in results:
        if r["verdict"] in ("fail", "error"):
            for reason in r["reasons"][:2]:
                reasons[reason.split(":")[0] + ": " + _generic(reason)] += 1
    return {
        "total": len(results),
        **{k: counts.get(k, 0) for k in ORDER},
        "flaky_passes": flaky,
        "requests": sum(r.get("requests", 0) for r in results),
        "privacy_failures": [r["id"] for r in results if r.get("hard_fail")],
        "seconds": round(sum(r.get("seconds", 0) for r in results), 1),
        "top_reasons": reasons.most_common(8),
    }


def _generic(reason):
    """Collapses scenario-specific numbers so similar failures group together."""
    import re
    body = reason.split(":", 1)[1].strip() if ":" in reason else reason
    return re.sub(r"\d+(\.\d+)?", "N", body)[:90]


def write_all(out_dir, results, meta):
    summary = summarize(results)
    with open(os.path.join(out_dir, "summary.json"), "w", encoding="utf-8") as f:
        json.dump({"meta": meta, "summary": summary, "results": results}, f, indent=1, ensure_ascii=False)
    write_junit(os.path.join(out_dir, "junit.xml"), results)
    write_markdown(os.path.join(out_dir, "report.md"), results, summary, meta)
    return summary


def write_junit(path, results):
    by_cat = collections.OrderedDict()
    for r in results:
        by_cat.setdefault(r["category"], []).append(r)
    root = ET.Element("testsuites", name="maya-e2e")
    for cat, rs in by_cat.items():
        suite = ET.SubElement(root, "testsuite", name=f"e2e.{cat}", tests=str(len(rs)),
                              failures=str(sum(r["verdict"] == "fail" for r in rs)),
                              errors=str(sum(r["verdict"] == "error" for r in rs)),
                              skipped=str(sum(r["verdict"] == "skip" for r in rs)),
                              time=str(sum(r.get("seconds", 0) for r in rs)))
        for r in rs:
            case = ET.SubElement(suite, "testcase", classname=f"e2e.{cat}", name=r["id"], time=str(r.get("seconds", 0)))
            text = "\n".join(r["reasons"])
            if r["verdict"] == "fail":
                ET.SubElement(case, "failure", message=(r["reasons"] or ["failed"])[0][:200]).text = text
            elif r["verdict"] == "error":
                ET.SubElement(case, "error", message=(r["reasons"] or ["error"])[0][:200]).text = text
            elif r["verdict"] == "skip":
                ET.SubElement(case, "skipped", message=(r["reasons"] or ["skipped"])[0][:200])
            ET.SubElement(case, "system-out").text = "\n".join(
                f"{'ok ' if c['ok'] else 'BAD'} {c['check']}: {c['detail']}" for c in r.get("checks", []))
    ET.ElementTree(root).write(path, encoding="utf-8", xml_declaration=True)


def write_markdown(path, results, s, meta):
    lines = [f"# Maya E2E run {meta['run_id']}", "",
             f"{s['pass']} passed, {s['fail']} failed, {s['error']} errors, {s['skip']} skipped "
             f"(of {s['total']}) in {s['seconds']}s; {s['requests']} Sarvam requests.", "",
             f"Device `{meta['serial']}` ({meta.get('device', '')}), APK sha256 `{meta.get('apk_sha256', '')[:12]}`. "
             f"Behaviour verdicts come from emulator state; the log-check pass adds the privacy rules (hard "
             f"failures) and the log invariants.", ""]
    if s.get("privacy_failures"):
        lines += ["**Privacy failures (Maya logged user content):** " + ", ".join(s["privacy_failures"]), ""]
    if s["flaky_passes"]:
        lines += ["Passed only on retry (flaky): " + ", ".join(s["flaky_passes"]), ""]
    if s["top_reasons"]:
        lines += ["## Top failure reasons", ""] + [f"- {n}x {reason}" for reason, n in s["top_reasons"]] + [""]
    weak = [r["id"] for r in results if r.get("weak") and r["verdict"] == "pass"]
    if weak:
        lines += ["## Weak passes", "",
                  "These passed on state alone, but state cannot see their main outcome (dry-run sends, spoken answers); "
                  "a `[verify]`-record judge still has to cover them: " + ", ".join(weak), ""]
    lines += ["## Scenarios", "", "| Result | Id | Category | Command | Seconds | Requests | Reasons |", "|---|---|---|---|---|---|---|"]
    for r in results:
        mark = r["verdict"].upper() if r["verdict"] in ("fail", "error") else r["verdict"]
        if r.get("flaky_pass"):
            mark += " (retry)"
        say = r["say"].replace("|", "/")
        reasons = "; ".join(r["reasons"]).replace("|", "/")[:300]
        lines.append(f"| {mark} | {r['id']} | {r['category']} | {say} | {r.get('seconds', 0)} | {r.get('requests', 0)} | {reasons} |")
    with open(path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
