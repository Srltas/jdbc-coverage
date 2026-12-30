package com.jdbccoverage.report.dashboard

import com.fasterxml.jackson.databind.SerializationFeature
import com.jdbccoverage.history.HistoryEntry
import com.jdbccoverage.model.ImplementationStatus
import com.jdbccoverage.model.ImplementationStatus.Companion.toLevel1
import com.jdbccoverage.model.JdbcScope
import com.jdbccoverage.model.SpecGroup
import com.jdbccoverage.report.json.createObjectMapper

/**
 * Renders the trend dashboard as a single self-contained HTML page:
 * data embedded as JSON, chart drawn by inline JS into an SVG, zero external
 * requests (works offline and on GitHub Pages alike).
 */
class DashboardRenderer {

    private val mapper = createObjectMapper().copy().disable(SerializationFeature.INDENT_OUTPUT)

    fun render(drivers: List<DriverDashboardData>): String {
        val payload = drivers.mapIndexed { i, d ->
            val last = d.entries.last()
            val prev = d.entries.dropLast(1).lastOrNull()
            mapOf<String, Any?>(
                "name" to last.driverName,
                "slug" to d.slug,
                "color" to PALETTE_LIGHT[i % PALETTE_LIGHT.size],
                "colorDark" to PALETTE_DARK[i % PALETTE_DARK.size],
                "segments" to specSegments(d.entries).map { segment ->
                    segment.map { mapOf("date" to it.date, "percent" to it.overallPercent, "spec" to it.specVersion) }
                },
                "last" to last,
                // A run measured under another spec is not comparable, so the table shows "-" (design 7).
                "prevPercent" to prev?.takeIf { it.specVersion == last.specVersion }?.overallPercent,
                "groups" to last.groups.map {
                    mapOf("group" to it.group, "implemented" to it.implemented, "total" to it.total)
                },
                "interfaces" to (
                    d.latest?.interfaces?.sortedBy { it.interfaceName.substringAfterLast('.') }?.map { iface ->
                        mapOf(
                            "name" to iface.interfaceName.substringAfterLast('.'),
                            "percent" to iface.coveragePercent,
                            "implemented" to iface.implemented,
                            "stub" to iface.stub,
                            "notFound" to iface.notFound,
                            "total" to iface.total,
                        )
                    } ?: emptyList()
                    ),
            )
        }
        return TEMPLATE
            .replace("__DATA__", embed(payload))
            .replace("__MAP__", embed(methodMap(drivers)))
            .replace("__CHANGES__", embed(recentChanges(drivers)))
    }

    // An unescaped </script> inside the JSON would close the data block early.
    private fun embed(value: Any?): String = mapper.writeValueAsString(value).replace("</", "<\\/")

    /**
     * Data of the method map: every MAIN method once, in an order only the spec decides, and
     * one index into the status list per method and driver. Null when there is no report.
     */
    private fun methodMap(drivers: List<DriverDashboardData>): Map<String, Any>? {
        val latest = drivers.mapNotNull { it.latest }
        val newest = latest.maxByOrNull { it.analyzedAt } ?: return null
        // Another spec version may measure other methods, which have no place in this map.
        val reports = latest.filter { it.specVersion == newest.specVersion }
        val interfaces = newest.interfaces
            .filter { JdbcScope.groupOf(it.interfaceName) == SpecGroup.MAIN }
            .sortedWith(compareBy({ -it.total }, { it.interfaceName.substringAfterLast('.') }))
        val methods = interfaces.flatMap { it.methods }.map { it.specMethod.displayName }
        val statuses = reports.flatMap { it.interfaces }.flatMap { it.methods }.map { it.status }.distinct()
        return mapOf(
            "interfaces" to interfaces.map { iface ->
                mapOf(
                    "name" to iface.interfaceName.substringAfterLast('.'),
                    "methods" to iface.methods.map { it.specMethod.matchKey },
                    "versions" to iface.methods.map { it.specMethod.jdbcVersion.display },
                )
            },
            "statuses" to statuses.map { describe(it) },
            "drivers" to reports.map { report ->
                val status = report.interfaces.flatMap { it.methods }.associate { it.specMethod.displayName to it.status }
                mapOf("name" to report.driverName, "statuses" to methods.map { statuses.indexOf(status.getValue(it)) })
            },
        )
    }

    /** Data of the recent changes: every run that found changed methods or started a new spec version, newest first. */
    private fun recentChanges(drivers: List<DriverDashboardData>): List<Map<String, Any?>> =
        drivers
            .flatMapIndexed { i, d -> d.entries.zipWithNext { previous, entry -> Triple(i, previous, entry) } }
            .filter { (_, previous, entry) -> entry.changes.isNotEmpty() || entry.specVersion != previous.specVersion }
            .sortedByDescending { (_, _, entry) -> entry.date }
            .map { (driver, previous, entry) ->
                mapOf(
                    "date" to entry.date,
                    "driver" to driver,
                    "spec" to entry.specVersion,
                    "previous" to previous.overallPercent.takeIf { entry.specVersion == previous.specVersion },
                    "percent" to entry.overallPercent,
                    "methods" to entry.changes.map {
                        mapOf(
                            "name" to it.method,
                            "before" to describe(ImplementationStatus.fromKey(it.before)),
                            "after" to describe(ImplementationStatus.fromKey(it.after)),
                        )
                    },
                )
            }

    private fun describe(status: ImplementationStatus) = mapOf("label" to status.label, "level" to status.toLevel1())

    companion object {
        // Validated categorical palette (dataviz six-checks, light surface):
        // worst adjacent CVD deltaE 24.2. Slots assigned by sorted slug order.
        val PALETTE_LIGHT = listOf("#2a78d6", "#1baf7a", "#eda100", "#008300", "#4a3aa7")
        val PALETTE_DARK = listOf("#3987e5", "#199e70", "#c98500", "#008300", "#9085e9")
    }
}

/**
 * Splits a driver's history into runs of consecutive entries measured under the same
 * spec version; the chart draws one line per segment (design 7). Boundaries come from
 * comparing neighbours' [HistoryEntry.specVersion], not from [HistoryEntry.specChanged]:
 * the first spec-2 entry (2026-07-06) was recorded with specChanged = false.
 */
internal fun specSegments(entries: List<HistoryEntry>): List<List<HistoryEntry>> {
    val segments = mutableListOf<MutableList<HistoryEntry>>()
    for (entry in entries) {
        val current = segments.lastOrNull()
        if (current != null && current.last().specVersion == entry.specVersion) {
            current.add(entry)
        } else {
            segments.add(mutableListOf(entry))
        }
    }
    return segments
}

private val TEMPLATE = """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>JDBC API Coverage</title>
<style>
:root {
  --surface: #fcfcfb; --text: #1a1a19; --text-2: #57564e; --grid: #e4e3dd; --card: #f4f3ef;
  --impl: #1a63a6; --stub: #c1121f; --hollow: #8b919d;
}
@media (prefers-color-scheme: dark) {
  :root { --surface: #1a1a19; --text: #ffffff; --text-2: #c3c2b7; --grid: #3a3935; --card: #242320;
          --impl: #4d9be0; --stub: #f0525e; --hollow: #6f7683; }
}
* { box-sizing: border-box; }
body { margin: 2rem auto; max-width: 1000px; padding: 0 1rem; background: var(--surface);
       color: var(--text); font: 15px/1.55 system-ui, sans-serif; }
h1 { font-size: 1.5rem; margin-bottom: .25rem; }
h2 { font-size: 1.1rem; margin: 2rem 0 .5rem; }
.meta { color: var(--text-2); font-size: .85rem; margin-top: 0; }
#chart-wrap { position: relative; }
#chart { max-width: 100%; height: auto; }
#tip { position: absolute; pointer-events: none; background: var(--card); color: var(--text);
       border: 1px solid var(--grid); border-radius: 6px; padding: .4rem .6rem;
       font-size: .8rem; white-space: nowrap; }
#legend { display: flex; flex-wrap: wrap; gap: 1rem; margin-top: .5rem; font-size: .85rem; }
.chip { display: inline-block; width: 12px; height: 12px; border-radius: 3px;
        margin-right: .35rem; vertical-align: -1px; }
table { border-collapse: collapse; width: 100%; font-size: .9rem; }
th, td { text-align: left; padding: .35rem .6rem; border-bottom: 1px solid var(--grid); }
th { color: var(--text-2); font-weight: 600; }
td.num, th.num { text-align: right; font-variant-numeric: tabular-nums; }
.up { color: #008300; } .down { color: #b3261e; } .flat { color: var(--text-2); }
@media (prefers-color-scheme: dark) { .up { color: #4cc24c; } .down { color: #f0525e; } }
#today .flat { white-space: nowrap; }
details { margin: .5rem 0; } summary { cursor: pointer; font-weight: 600; }
.day summary { font-weight: 400; font-variant-numeric: tabular-nums; }
.day summary > span { display: inline-block; margin-right: .9rem; }
.day summary > span:nth-child(2) { min-width: 12.5rem; }
.day summary > span:nth-child(3) { min-width: 5.5rem; }
.change { font-size: .85rem; padding: .1rem 0 .1rem 1.1rem; }
.change code, #map-read code { overflow-wrap: anywhere; }
.spec-note { color: var(--text-2); font-size: .8rem; }
.spec-note a { color: inherit; }
#map-drivers { display: flex; flex-wrap: wrap; gap: .4rem; margin: .75rem 0; }
#map-drivers label { position: relative; border: 1px solid var(--grid); border-radius: 6px;
                     padding: .3rem .7rem; font-size: .85rem; cursor: pointer; }
#map-drivers input { position: absolute; opacity: 0; }
#map-drivers label:has(:checked) { background: var(--card); border-color: var(--text-2); font-weight: 600; }
#map-drivers label:has(:focus-visible), #map-body:focus-visible { outline: 2px solid var(--text); outline-offset: 2px; }
.sq { display: inline-block; width: 13px; height: 13px; border-radius: 2px; background: var(--impl); }
.sq.STUB { background: var(--stub); }
.sq.NOT_FOUND { background: none; box-shadow: inset 0 0 0 1.5px var(--hollow); }
.sq.current { outline: 2px solid var(--text); outline-offset: 1px; }
#map-legend, #map-read { display: flex; flex-wrap: wrap; gap: .2rem 1.1rem; margin: 0; font-size: .88rem; }
#map-legend .sq, #map-read .sq, .change .sq { width: 11px; height: 11px; margin-right: .4rem; vertical-align: -1px; }
#map-body { display: flex; flex-wrap: wrap; gap: 14px 26px; margin: .9rem 0; }
#map-body > div { max-width: 100%; }
#map-body > .wide { flex: 1 0 100%; }
#map-body h3 { font-size: .82rem; margin: 0 0 4px; }
#map-body h3 span { font-weight: 400; color: var(--text-2); margin-left: .35rem; }
.cells { display: flex; flex-wrap: wrap; gap: 2px; cursor: crosshair; }
.cells .sq { scroll-margin-bottom: 10rem; }
#map-read { position: sticky; bottom: 0; padding: .55rem 0; background: var(--surface); border-top: 1px solid var(--grid); }
#map-read .method { flex: 1 0 100%; }
@media (max-width: 640px) {
  #details table { font-size: .8rem; }
  #details th, #details td { padding: .35rem .2rem; }
  #details td:first-child { overflow-wrap: anywhere; }
  /* The table of today takes two lines per driver: name and commit, then the numbers. */
  #today, #today thead, #today tbody { display: block; }
  #today tr { display: grid; grid-template-columns: 1.3fr repeat(5, 1fr); gap: .1rem .3rem; padding: .4rem 0;
              border-bottom: 1px solid var(--grid); }
  #today th, #today td { padding: 0; border: 0; }
  #today th { font-size: .75rem; }
  #today tr > :first-child { grid-column: 1 / 5; }
  #today tr > :last-child { grid-area: 1 / 5 / 2 / 7; text-align: right; }
}
</style>
</head>
<body>
<h1>JDBC API Coverage</h1>
<p class="meta" id="meta"></p>

<h2>Trend</h2>
<div id="chart-wrap">
  <svg id="chart" role="img" aria-label="Coverage trend by driver"></svg>
  <div id="tip" hidden></div>
</div>
<div id="legend"></div>
<p class="spec-note">Coverage counts spec methods whose body in the measured driver class is not a recognized stub. It does not check correctness. <a href="https://github.com/Srltas/jdbc-coverage/blob/main/docs/ANALYSIS_RULES.md">How methods are classified</a></p>

<h2>Today</h2>
<table id="today">
  <thead><tr><th>Driver</th><th class="num">Coverage</th><th class="num">vs prev</th>
  <th class="num">&le;4.2</th><th class="num">Impl</th><th class="num">Stub</th>
  <th class="num">Missing</th><th>Commit</th></tr></thead>
  <tbody></tbody>
</table>

<section id="map" hidden>
<h2>Method map</h2>
<p class="spec-note">One square is one JDBC (core) method, the set behind the coverage figure. A method keeps its place for every driver and every run, and newer JDBC versions come last in each interface.</p>
<div id="map-drivers" role="radiogroup" aria-label="Driver"></div>
<p id="map-legend"></p>
<div id="map-body" tabindex="0" role="img"></div>
<p id="map-read" aria-live="polite">Point at a square to see the method and its status in every driver. With the keyboard: left and right move by method, up and down by interface.</p>
</section>

<h2>Recent changes</h2>
<p class="spec-note">Days on which the status of a method changed. Open a day to see its methods.</p>
<div id="changes"></div>

<h2>Per-driver detail</h2>
<div id="details"></div>

<script type="application/json" id="data">__DATA__</script>
<script type="application/json" id="map-data">__MAP__</script>
<script type="application/json" id="changes-data">__CHANGES__</script>
<script>
"use strict";
var data = JSON.parse(document.getElementById("data").textContent);
// The trend arrives split into spec segments (one line each); series is the same points, flat.
data.forEach(function (d) { d.series = [].concat.apply([], d.segments); });
var dark = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)").matches;
function colorOf(d) { return dark ? d.colorDark : d.color; }
function fmt(x) { return x == null ? "-" : x.toFixed(1); }
function deltaHtml(before, now) {
  var delta = now - before;
  return before == null ? '<span class="flat">-</span>'
    : Math.abs(delta) < 0.05 ? '<span class="flat">=</span>'
    : delta > 0 ? '<span class="up">+' + delta.toFixed(1) + '</span>'
    : '<span class="down">' + delta.toFixed(1) + '</span>';
}
function add(parent, tag, className, text) {
  var e = document.createElement(tag);
  if (className) e.className = className;
  if (text) e.textContent = text;
  parent.appendChild(e);
  return e;
}

// meta line
var allDates = [];
data.forEach(function (d) { d.series.forEach(function (p) { allDates.push(p.date); }); });
allDates = Array.from(new Set(allDates)).sort();
var lastD = allDates[allDates.length - 1];
var newest = data.filter(function (d) { return d.last.date === lastD; })[0].last;
document.getElementById("meta").textContent =
  "Generated " + lastD + " - " + newest.specVersion + " - tool v" + newest.toolVersion;

// ---- trend chart -----------------------------------------------------------
var wrap = document.getElementById("chart-wrap");
var W = Math.min(960, wrap.clientWidth), H = 380, PAD = { l: 48, r: 0, t: 16, b: 32 };
var svgNS = "http://www.w3.org/2000/svg";
var svg = document.getElementById("chart");
svg.setAttribute("viewBox", "0 0 " + W + " " + H);
svg.setAttribute("width", W);
function el(tag, attrs, text) {
  var e = document.createElementNS(svgNS, tag);
  Object.keys(attrs).forEach(function (k) { e.setAttribute(k, attrs[k]); });
  if (text) e.textContent = text;
  return e;
}
// Labels at the right edge, created first because the margin has to fit the longest one.
// On a phone there is no room for the driver names, which the legend repeats.
var ends = data.map(function (d) {
  var label = el("text", { fill: colorOf(d), "font-size": 12, "font-weight": 600 },
    (W < 640 ? "" : d.name + " ") + fmt(d.last.overallPercent));
  svg.appendChild(label);
  PAD.r = Math.max(PAD.r, label.getComputedTextLength() + 16);
  return { text: label };
});
var iw = W - PAD.l - PAD.r, ih = H - PAD.t - PAD.b;
function x(i) { return PAD.l + (allDates.length < 2 ? iw / 2 : i * iw / (allDates.length - 1)); }
function y(p) { return PAD.t + ih - (p / 100) * ih; }
var css = getComputedStyle(document.documentElement);
var gridColor = css.getPropertyValue("--grid").trim();
var text2 = css.getPropertyValue("--text-2").trim();
[0, 20, 40, 60, 80, 100].forEach(function (v) {
  svg.appendChild(el("line", { x1: PAD.l, y1: y(v), x2: W - PAD.r, y2: y(v), stroke: gridColor, "stroke-width": 1 }));
  svg.appendChild(el("text", { x: PAD.l - 8, y: y(v) + 4, "text-anchor": "end", fill: text2, "font-size": 11 }, String(v)));
});
var first = allDates[0], mid = allDates[Math.floor((allDates.length - 1) / 2)];
[[first, 0], [mid, Math.floor((allDates.length - 1) / 2)], [lastD, allDates.length - 1]].forEach(function (pair) {
  svg.appendChild(el("text", { x: x(pair[1]), y: H - 8, "text-anchor": "middle", fill: text2, "font-size": 11 }, pair[0]));
});
// Spec boundaries (design 7): a dashed marker where a driver's spec version changes,
// drawn under the data lines; one marker per date and spec across drivers.
var marks = {};
data.forEach(function (d) {
  d.segments.slice(1).forEach(function (seg) { marks[seg[0].date + " " + seg[0].spec] = seg[0]; });
});
Object.keys(marks).sort().forEach(function (k) {
  var bx = x(allDates.indexOf(marks[k].date));
  svg.appendChild(el("line", { x1: bx, y1: PAD.t, x2: bx, y2: PAD.t + ih, stroke: text2,
    "stroke-width": 1.5, "stroke-dasharray": "6,4" }));
  svg.appendChild(el("text", { x: bx + 4, y: PAD.t - 4, fill: text2, "font-size": 11 }, marks[k].spec));
});
data.forEach(function (d, i) {
  // One line per spec segment; a segment with a single run is drawn as a dot.
  d.segments.forEach(function (seg) {
    if (seg.length === 1) {
      svg.appendChild(el("circle", { cx: x(allDates.indexOf(seg[0].date)), cy: y(seg[0].percent), r: 4,
        fill: colorOf(d) }));
      return;
    }
    var pts = seg.map(function (p) { return x(allDates.indexOf(p.date)) + "," + y(p.percent); }).join(" ");
    svg.appendChild(el("polyline", { points: pts, fill: "none", stroke: colorOf(d), "stroke-width": 2,
      "stroke-linejoin": "round", "stroke-linecap": "round" }));
  });
  var lastP = d.series[d.series.length - 1];
  var lx = x(allDates.indexOf(lastP.date)), ly = y(lastP.percent);
  svg.appendChild(el("circle", { cx: lx, cy: ly, r: 4, fill: colorOf(d) }));
  ends[i].y = ly;
});
// Close values would put names on top of each other: push neighbours apart evenly, none above the chart.
ends.sort(function (a, b) { return a.y - b.y; });
for (var pass = 0; pass < 100; pass++) {
  ends[0].y = Math.max(ends[0].y, PAD.t);
  for (var n = 1; n < ends.length; n++) {
    var push = (14 - ends[n].y + ends[n - 1].y) / 2;
    if (push > 0) { ends[n - 1].y -= push; ends[n].y += push; }
  }
}
ends.forEach(function (e) { e.text.setAttribute("x", W - PAD.r + 8); e.text.setAttribute("y", e.y + 4); });

// hover crosshair + tooltip
var tip = document.getElementById("tip");
var cross = el("line", { y1: PAD.t, y2: PAD.t + ih, stroke: text2, "stroke-width": 1, "stroke-dasharray": "3,3" });
cross.setAttribute("visibility", "hidden");
svg.appendChild(cross);
svg.addEventListener("mousemove", function (ev) {
  var rect = svg.getBoundingClientRect();
  var mx = (ev.clientX - rect.left) * (W / rect.width);
  var idx = 0, best = 1e9;
  allDates.forEach(function (d, i) { var dist = Math.abs(x(i) - mx); if (dist < best) { best = dist; idx = i; } });
  cross.setAttribute("x1", x(idx)); cross.setAttribute("x2", x(idx));
  cross.setAttribute("visibility", "visible");
  var lines = ["<b>" + allDates[idx] + "</b>"];
  data.forEach(function (d) {
    var p = d.series.filter(function (s) { return s.date === allDates[idx]; })[0];
    if (p) lines.push('<span class="chip" style="background:' + colorOf(d) + '"></span>' + d.name + " " + fmt(p.percent) + "%");
  });
  tip.innerHTML = lines.join("<br>");
  tip.hidden = false;
  tip.style.left = Math.min(x(idx) * rect.width / W, wrap.clientWidth - tip.offsetWidth) + "px";
  tip.style.top = "10px";
});
svg.addEventListener("mouseleave", function () { tip.hidden = true; cross.setAttribute("visibility", "hidden"); });

// legend
var legend = document.getElementById("legend");
data.forEach(function (d) {
  var span = document.createElement("span");
  span.innerHTML = '<span class="chip" style="background:' + colorOf(d) + '"></span>' + d.name;
  legend.appendChild(span);
});

// ---- today table -----------------------------------------------------------
var tbody = document.querySelector("#today tbody");
data.forEach(function (d) {
  var last = d.last;
  // A driver that could not be measured today keeps its last numbers, so say how old they are.
  var asOf = last.date === lastD ? "" : ' <span class="flat">as of ' + last.date + "</span>";
  var c42 = (last.cumulative || []).filter(function (c) { return c.version === "4.2"; })[0];
  var c42Html = c42 ? (100 * c42.implemented / c42.total).toFixed(1) : "-";
  var commit = last.sourceCommit ? last.sourceCommit.substring(0, 10) : "-";
  var tr = document.createElement("tr");
  tr.innerHTML = '<td><span class="chip" style="background:' + colorOf(d) + '"></span>' + last.driverName + asOf + "</td>" +
    '<td class="num"><b>' + fmt(last.overallPercent) + '%</b></td>' +
    '<td class="num">' + deltaHtml(d.prevPercent, last.overallPercent) + "</td>" +
    '<td class="num">' + c42Html + "%</td>" +
    '<td class="num">' + last.implemented + "</td>" +
    '<td class="num">' + last.stub + "</td>" +
    '<td class="num">' + last.notFound + "</td>" +
    "<td><code>" + commit + "</code></td>";
  tbody.appendChild(tr);
});

// ---- method map ------------------------------------------------------------
// One square per JDBC (core) method in spec order, so a method keeps its place across drivers and runs.
(function () {
  var map = JSON.parse(document.getElementById("map-data").textContent);
  if (!map) return;
  document.getElementById("map").hidden = false;
  var body = document.getElementById("map-body"), read = document.getElementById("map-read");
  var methods = [], starts = [], squares = [], shown = map.drivers[0], current = -1;
  map.interfaces.forEach(function (f, k) {
    starts.push(methods.length);
    f.methods.forEach(function (m, j) { methods.push({ name: f.name + "." + m, version: f.versions[j], iface: k }); });
  });
  function statusAt(d, i) { return map.statuses[d.statuses[i]]; }
  function draw() {
    var n = { IMPLEMENTED: 0, STUB: 0, NOT_FOUND: 0 };
    squares = [];
    body.textContent = "";
    map.interfaces.forEach(function (f) {
      var box = add(body, "div", f.methods.length > 40 ? "wide" : ""), head = add(box, "h3", "", f.name);
      var cells = add(box, "div", "cells"), before = n.IMPLEMENTED;
      f.methods.forEach(function () {
        var level = statusAt(shown, squares.length).level;
        n[level]++;
        squares.push(add(cells, "i", "sq " + level));
      });
      add(head, "span", "", (n.IMPLEMENTED - before) + "/" + f.methods.length);
    });
    var legend = document.getElementById("map-legend");
    legend.textContent = "";
    add(legend, "b", "", (100 * n.IMPLEMENTED / methods.length).toFixed(1) + "%");
    [["IMPLEMENTED", "implemented"], ["STUB", "stub"], ["NOT_FOUND", "missing"]].forEach(function (l) {
      var item = add(legend, "span");
      add(item, "i", "sq " + l[0]);
      item.appendChild(document.createTextNode(n[l[0]] + " " + l[1]));
    });
    body.setAttribute("aria-label", shown.name + ": " + n.IMPLEMENTED + " implemented, " + n.STUB + " stub, " +
      n.NOT_FOUND + " missing of " + methods.length + " methods");
    if (current >= 0) squares[current].classList.add("current");
  }
  function show(i) {
    if (!squares[i]) return;
    if (current >= 0) squares[current].classList.remove("current");
    current = i;
    squares[i].classList.add("current");
    read.textContent = "";
    var line = add(read, "span", "method");
    add(line, "code", "", methods[i].name);
    add(line, "span", "flat", " JDBC " + methods[i].version);
    map.drivers.forEach(function (d) {
      var s = statusAt(d, i), item = add(read, "span");
      add(item, "i", "sq " + s.level);
      item.appendChild(document.createTextNode(d.name + ": " + s.label));
    });
  }
  map.drivers.forEach(function (d) {
    var label = add(document.getElementById("map-drivers"), "label"), input = add(label, "input");
    input.type = "radio"; input.name = "map-driver"; input.checked = d === shown;
    input.addEventListener("change", function () { shown = d; draw(); });
    label.appendChild(document.createTextNode(d.name));
  });
  ["pointerover", "click"].forEach(function (type) {
    body.addEventListener(type, function (ev) { show(squares.indexOf(ev.target)); });
  });
  body.addEventListener("keydown", function (ev) {
    var step = { ArrowRight: 1, ArrowLeft: -1 }[ev.key], jump = { ArrowDown: 1, ArrowUp: -1 }[ev.key];
    if (!step && !jump) return;
    ev.preventDefault();
    show(current < 0 ? 0 : step ? current + step : starts[methods[current].iface + jump]);
    squares[current].scrollIntoView({ block: "nearest" });
  });
  draw();
})();

// ---- recent changes --------------------------------------------------------
(function () {
  var changes = JSON.parse(document.getElementById("changes-data").textContent), shown = 10;
  var list = document.getElementById("changes");
  if (!changes.length) add(list, "p", "spec-note", "No changes yet.");
  changes.forEach(function (c, i) {
    if (i === shown) {
      list = add(list, "details");
      add(list, "summary", "", "Older changes (" + (changes.length - shown) + ")");
    }
    var d = data[c.driver], newSpec = c.previous == null, count = c.methods.length;
    var day = add(list, "details", "day");
    add(day, "summary").innerHTML = "<span>" + c.date + "</span>" +
      '<span><span class="chip" style="background:' + colorOf(d) + '"></span>' + d.name + "</span>" +
      "<span><b>" + fmt(c.percent) + "%</b> " + deltaHtml(c.previous, c.percent) + "</span>" +
      "<span>" + (newSpec ? "new " + c.spec : count + (count === 1 ? " method" : " methods")) + "</span>";
    if (newSpec) {
      add(day, "p", "spec-note", "First run under " + c.spec + ", so it cannot be compared with the day before.");
    }
    c.methods.forEach(function (m) {
      var line = add(day, "div", "change");
      add(line, "i", "sq " + m.before.level);
      add(line, "i", "sq " + m.after.level);
      add(line, "code", "", m.name);
      add(line, "span", "flat", " " + m.before.label + " \u2192 " + m.after.label);
    });
  });
})();

// ---- per-driver detail -----------------------------------------------------
var details = document.getElementById("details");
data.forEach(function (d) {
  var det = document.createElement("details");
  var sum = document.createElement("summary");
  sum.textContent = d.name;
  det.appendChild(sum);
  // By-group coverage: headline is JDBC (MAIN); Peripheral and XA/JTA are reported separately.
  var groups = d.groups || [];
  var groupLabel = { MAIN: "JDBC (core)", PERIPHERAL: "Peripheral", XA: "XA / JTA" };
  var groupRows = groups.map(function (g) {
    var pct = g.total === 0 ? 0 : 100 * g.implemented / g.total;
    return "<tr><td>" + (groupLabel[g.group] || g.group) + '</td><td class="num">' +
      pct.toFixed(1) + '%</td><td class="num">' + g.implemented + "/" + g.total + "</td></tr>";
  }).join("");
  if (groupRows) {
    det.innerHTML += '<table><thead><tr><th>Group</th><th class="num">Coverage</th><th class="num">Impl/Total</th></tr></thead><tbody>' + groupRows + "</tbody></table>";
  }
  var cum = d.last.cumulative || [];
  // Per-version, not cumulative: each boundary minus the previous one. The
  // cumulative list only holds versions present in the spec, so consecutive
  // differences are exactly the methods introduced at that version.
  var rows = cum.map(function (c, i) {
    var prev = i > 0 ? cum[i - 1] : null;
    var impl = c.implemented - (prev ? prev.implemented : 0);
    var total = c.total - (prev ? prev.total : 0);
    var pct = total === 0 ? 0 : 100 * impl / total;
    return "<tr><td>" + c.version + '</td><td class="num">' +
      pct.toFixed(1) + '%</td><td class="num">' +
      impl + "/" + total + "</td></tr>";
  }).join("");
  var ifaceRows = (d.interfaces || []).map(function (f) {
    return "<tr><td>" + f.name + '</td><td class="num">' + fmt(f.percent) + '%</td><td class="num">' +
      f.implemented + '</td><td class="num">' + f.stub + '</td><td class="num">' + f.notFound + "</td></tr>";
  }).join("");
  det.innerHTML += '<table style="margin-top:.75rem"><thead><tr><th>Version</th><th class="num">Coverage</th><th class="num">Impl/Total</th></tr></thead><tbody>' + rows + "</tbody></table>";
  if (ifaceRows) {
    det.innerHTML += '<table style="margin-top:.75rem"><thead><tr><th>Interface</th><th class="num">Coverage</th><th class="num">Impl</th><th class="num">Stub</th><th class="num">Missing</th></tr></thead><tbody>' + ifaceRows + "</tbody></table>";
  }
  details.appendChild(det);
});
</script>
</body>
</html>
"""
