#!/usr/bin/env python3
"""Preflight: confirm every pinned version in gradle.properties exists in the
OFFICIAL metadata, and that the wrapper matches. Fails with actionable output.
Compatibility BETWEEN tools (Loom<->Gradle, Loom<->MC) is stated by the Loom
release notes and is NOT machine-checkable here; the real proof is the build."""
import json, re, sys, urllib.request, xml.etree.ElementTree as ET

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "kai-verify/1"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read().decode("utf-8")

def props(path="gradle.properties"):
    out = {}
    for line in open(path, encoding="utf-8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1); out[k.strip()] = v.strip()
    return out

def maven_versions(url):
    return [v.text for v in ET.fromstring(get(url)).iter("version")]

def vkey(v): return [int(x) if x.isdigit() else 0 for x in re.split(r"[.+\-]", v)]

p = props(); errors = []; mc = p["minecraft_version"]

def check(name, ok, have, candidates):
    if ok:
        print(f"OK    {name} = {have}")
    else:
        print(f"FAIL  {name} = {have}  (not found in official metadata)")
        if candidates: print("      real candidates (newest first): " + ", ".join(candidates[:6]))
        errors.append(name)

try:
    games = [g["version"] for g in json.loads(get("https://meta.fabricmc.net/v2/versions/game"))]
    check("minecraft_version", mc in games, mc, [])
    loaders = [l["version"] for l in json.loads(get("https://meta.fabricmc.net/v2/versions/loader"))]
    check("loader_version", p["loader_version"] in loaders, p["loader_version"], loaders)
    yarn = [y["version"] for y in json.loads(get(f"https://meta.fabricmc.net/v2/versions/yarn/{mc}"))]
    check("yarn_mappings", p["yarn_mappings"] in yarn, p["yarn_mappings"], yarn)
    api = maven_versions("https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml")
    api_mc = sorted([v for v in api if v.endswith("+" + mc)], key=vkey, reverse=True)
    check("fabric_version", p["fabric_version"] in api and p["fabric_version"].endswith("+" + mc),
          p["fabric_version"], api_mc)
    loom = maven_versions("https://maven.fabricmc.net/net/fabricmc/fabric-loom/maven-metadata.xml")
    check("loom_version", p["loom_version"] in loom, p["loom_version"],
          sorted([v for v in loom if "SNAPSHOT" not in v], key=vkey, reverse=True))
    gv = [v["version"] for v in json.loads(get("https://services.gradle.org/versions/all"))]
    check("gradle_version", p["gradle_version"] in gv, p["gradle_version"],
          [v for v in gv if re.fullmatch(r"\d+\.\d+(\.\d+)?", v)])
except Exception as e:  # network/parse failure must NOT silently pass
    print(f"FAIL  could not reach official metadata: {e}"); sys.exit(2)

wrap = open("gradle/wrapper/gradle-wrapper.properties", encoding="utf-8").read()
if f"gradle-{p['gradle_version']}-bin.zip" not in wrap:
    print("FAIL  gradle-wrapper.properties distributionUrl does not match gradle_version"); errors.append("wrapper")
else:
    print("OK    wrapper matches gradle_version")

if errors:
    print("\nBUILD STOPPED: fix the FAIL lines in gradle.properties (and the wrapper URL), then re-run.")
    sys.exit(1)
print("\nAll pinned versions exist upstream. Tool-to-tool compatibility is proven by the build step.")
