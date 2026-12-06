package com.yubi.bondpricing.cli;

import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.CreditRating;
import com.yubi.bondpricing.elasticity.MarketClearingResult;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Generates a self-contained HTML analytical dashboard with inline SVG charts
 * (Yield Curves, Price-Yield Convexity, Demand & Elasticity Curve, Benchmark Throughput)
 * requiring zero external CDNs or browser dependencies.
 */
public final class HtmlReportGenerator {
    private HtmlReportGenerator() {}

    public static void writeReport(
            Path outHtml,
            List<BondSpec> portfolio,
            List<PricingResult> results,
            MarketSnapshot market,
            MarketClearingResult clearing,
            BenchmarkRunner.BenchmarkSummary bench) throws IOException {

        Files.createDirectories(outHtml.getParent());

        String yieldSvg = buildYieldCurveSvg(market);
        String elasticitySvg = buildElasticitySvg(clearing);
        String convexitySvg = buildPriceYieldSvg(portfolio.get(0), market, results.get(0));
        String benchSvg = buildBenchmarkSvg(bench);

        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < portfolio.size(); i++) {
            BondSpec b = portfolio.get(i);
            PricingResult r = results.get(i);
            rows.append(String.format(Locale.ROOT,
                    "<tr><td><strong>%s</strong></td><td>%s</td><td>%s</td><td>%s</td>"
                            + "<td class='num'>%.4f</td><td class='num'>%.4f</td><td class='num'>%.4f</td>"
                            + "<td class='num'>%.3f%%</td><td class='num'>%.3f%%</td><td class='num'>%.1f</td>"
                            + "<td class='num'>%.3f</td><td class='num'>%.2f</td><td class='num'>%.4f</td></tr>%n",
                    esc(b.bondId()), esc(b.bondType().name()), esc(b.creditRating().name()),
                    esc(b.dayCount().name()),
                    r.dirtyPricePer100(), r.cleanPricePer100(), r.accruedInterestPer100(),
                    r.ytm() * 100.0, r.yieldToWorst() * 100.0, r.zSpreadBps(),
                    r.modifiedDuration(), r.convexity(), r.dv01()));
        }

        StringBuilder html = new StringBuilder();
        html.append("""
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <title>Yubi Fixed-Income Bond Pricing & Elasticity Report</title>
                <style>
                  :root { --bg:#0b1020; --card:#131a2e; --border:#233055; --text:#e6ecf8; --muted:#8fa1c7; --accent:#38bdf8; --good:#34d399; --warn:#fbbf24; }
                  * { box-sizing:border-box; }
                  body { margin:0; padding:24px; background:var(--bg); color:var(--text); font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif; line-height:1.45; }
                  h1,h2,h3 { margin:0 0 10px 0; font-weight:650; }
                  .container { max-width:1280px; margin:0 auto; }
                  .header { display:flex; justify-content:space-between; align-items:flex-end; border-bottom:1px solid var(--border); padding-bottom:14px; margin-bottom:20px; }
                  .badge { background:#182442; color:var(--accent); border:1px solid var(--border); padding:4px 10px; border-radius:999px; font-size:12px; font-weight:600; }
                  .kpis { display:grid; grid-template-columns:repeat(auto-fit,minmax(210px,1fr)); gap:14px; margin-bottom:20px; }
                  .kpi { background:var(--card); border:1px solid var(--border); border-radius:10px; padding:14px 16px; }
                  .kpi .label { color:var(--muted); font-size:12px; text-transform:uppercase; letter-spacing:0.04em; }
                  .kpi .val { font-size:24px; font-weight:700; margin-top:4px; color:var(--text); }
                  .kpi .sub { font-size:12px; color:var(--good); margin-top:2px; }
                  .grid2 { display:grid; grid-template-columns:repeat(auto-fit,minmax(520px,1fr)); gap:16px; margin-bottom:20px; }
                  .card { background:var(--card); border:1px solid var(--border); border-radius:10px; padding:16px; overflow-x:auto; }
                  table { width:100%; border-collapse:collapse; font-size:13px; }
                  th,td { padding:8px 10px; border-bottom:1px solid var(--border); text-align:left; white-space:nowrap; }
                  th { color:var(--muted); font-weight:600; font-size:12px; text-transform:uppercase; }
                  td.num, th.num { text-align:right; font-variant-numeric:tabular-nums; }
                  .mono { font-family:ui-monospace,SFMono-Regular,Consolas,monospace; font-size:12px; color:var(--muted); }
                </style>
                </head>
                <body>
                <div class="container">
                <div class="header">
                  <div>
                    <h1>High-Precision Bond Pricing &amp; Demand Elasticity Engine</h1>
                    <div class="mono">Deterministic Fixed-Point Cash Flows &bull; Hybrid Newton-Brent &bull; Arbitrage-Checked Curves &bull; Book-Building Clearing</div>
                  </div>
                  <div class="badge">Java 21 Zero-Dependency Engine</div>
                </div>
                """);

        html.append(String.format(Locale.ROOT, """
                <div class="kpis">
                  <div class="kpi"><div class="label">Parallel Throughput (%d bonds)</div><div class="val">%,.0f bonds/s</div><div class="sub">%.1fx faster than naive baseline</div></div>
                  <div class="kpi"><div class="label">Single-Bond Latency (p50 / p99)</div><div class="val">%.1f &micro;s / %.1f &micro;s</div><div class="sub">p99.9: %.1f &micro;s</div></div>
                  <div class="kpi"><div class="label">Clearing Price &amp; Yield (%s)</div><div class="val">%.4f @ %.3f%%</div><div class="sub">Price Elasticity &epsilon;P = %.3f (%s)</div></div>
                  <div class="kpi"><div class="label">Concurrency Determinism</div><div class="val">%s</div><div class="sub mono">SHA256: %s...</div></div>
                </div>
                """,
                bench.bondCount(), bench.parThroughputBps(), bench.speedupParVsNaive(),
                bench.p50LatencyUs(), bench.p99LatencyUs(), bench.p999LatencyUs(),
                esc(clearing.bondId()), clearing.clearingDirtyPricePer100(), clearing.clearingYield() * 100.0,
                clearing.clearingPriceElasticity(), clearing.elasticityRegime().name(),
                bench.bitwiseDeterministic() ? "BIT-EXACT MATCH" : "MISMATCH",
                bench.sha256Parallel().substring(0, 14)));

        html.append("<div class='grid2'>");
        html.append("<div class='card'><h3>1. Sovereign &amp; Credit Term Structure (%)</h3>").append(yieldSvg).append("</div>");
        html.append("<div class='card'><h3>2. Price–Yield Convexity Profile</h3>").append(convexitySvg).append("</div>");
        html.append("<div class='card'><h3>3. Demand Book &amp; Price Elasticity (&epsilon;<sub>P</sub>)</h3>").append(elasticitySvg).append("</div>");
        html.append("<div class='card'><h3>4. Throughput Speedup Benchmark</h3>").append(benchSvg).append("</div>");
        html.append("</div>");

        html.append("<div class='card'><h3>Sample Portfolio Valuation &amp; Risk Greeks</h3><table><thead><tr>")
                .append("<th>Bond ID</th><th>Type</th><th>Rating</th><th>Day Count</th>")
                .append("<th class='num'>Dirty</th><th class='num'>Clean</th><th class='num'>Accrued</th>")
                .append("<th class='num'>YTM</th><th class='num'>YTW</th><th class='num'>Z-Sprd(bps)</th>")
                .append("<th class='num'>ModDur</th><th class='num'>Convexity</th><th class='num'>DV01</th>")
                .append("</tr></thead><tbody>").append(rows).append("</tbody></table></div>");

        html.append("</div></body></html>");
        Files.writeString(outHtml, html.toString(), StandardCharsets.UTF_8);
    }

    private static String buildYieldCurveSvg(MarketSnapshot market) {
        double[] tenors = {0.25, 0.5, 1, 2, 3, 5, 7, 10, 15, 20, 30};
        double[] rf = new double[tenors.length];
        double[] aaa = new double[tenors.length];
        double[] aPlus = new double[tenors.length];
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < tenors.length; i++) {
            rf[i] = market.riskFreeCurve().zeroRate(tenors[i]) * 100.0;
            aaa[i] = rf[i] + market.creditSpreadRate(CreditRating.AAA, tenors[i]) * 100.0;
            aPlus[i] = rf[i] + market.creditSpreadRate(CreditRating.A_PLUS, tenors[i]) * 100.0;
            minY = Math.min(minY, rf[i]);
            maxY = Math.max(maxY, aPlus[i]);
        }
        minY -= 0.3;
        maxY += 0.3;

        StringBuilder svg = new StringBuilder();
        svg.append("<svg viewBox='0 0 540 240' width='100%' height='240'>");
        drawAxes(svg, 540, 240, minY, maxY, "0Y", "30Y", "%");
        svg.append(polyline(tenors, rf, 0.0, 30.0, minY, maxY, "#38bdf8"));
        svg.append(polyline(tenors, aaa, 0.0, 30.0, minY, maxY, "#34d399"));
        svg.append(polyline(tenors, aPlus, 0.0, 30.0, minY, maxY, "#fbbf24"));
        svg.append("<text x='70' y='24' fill='#38bdf8' font-size='11'>G-Sec</text>");
        svg.append("<text x='130' y='24' fill='#34d399' font-size='11'>AAA</text>");
        svg.append("<text x='180' y='24' fill='#fbbf24' font-size='11'>A+</text>");
        svg.append("</svg>");
        return svg.toString();
    }

    private static String buildPriceYieldSvg(BondSpec bond, MarketSnapshot market, PricingResult fair) {
        int n = 25;
        double[] ys = new double[n];
        double[] ps = new double[n];
        double center = fair.ytm();
        double minY = Math.max(0.01, center - 0.025);
        double maxY = center + 0.025;
        double minP = Double.POSITIVE_INFINITY, maxP = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            double y = minY + (maxY - minY) * i / (n - 1);
            ys[i] = y * 100.0;
            ps[i] = BondPricer.priceFromYield(bond, market.valuationEpochDay(), market.riskFreeCurve(), y);
            minP = Math.min(minP, ps[i]);
            maxP = Math.max(maxP, ps[i]);
        }
        StringBuilder svg = new StringBuilder();
        svg.append("<svg viewBox='0 0 540 240' width='100%' height='240'>");
        drawAxes(svg, 540, 240, minP, maxP,
                String.format(Locale.ROOT, "%.1f%%", minY * 100.0),
                String.format(Locale.ROOT, "%.1f%%", maxY * 100.0), "");
        svg.append(polyline(ys, ps, minY * 100.0, maxY * 100.0, minP, maxP, "#38bdf8"));
        double cx = mapX(center * 100.0, minY * 100.0, maxY * 100.0);
        double cy = mapY(fair.dirtyPricePer100(), minP, maxP);
        svg.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='5' fill='#34d399'/>", cx, cy));
        svg.append(String.format(Locale.ROOT,
                "<text x='%.1f' y='%.1f' fill='#34d399' font-size='11'>Fair (%.2f%%, %.2f)</text>",
                Math.min(cx + 8, 390.0), Math.max(cy - 8, 22.0), center * 100.0, fair.dirtyPricePer100()));
        svg.append("</svg>");
        return svg.toString();
    }

    private static String buildElasticitySvg(MarketClearingResult clearing) {
        List<MarketClearingResult.DemandCurvePoint> pts = clearing.demandCurve();
        if (pts.isEmpty()) {
            return "<svg viewBox='0 0 540 240' width='100%' height='240'></svg>";
        }
        int n = pts.size();
        double[] ps = new double[n];
        double[] qs = new double[n];
        double minP = Double.POSITIVE_INFINITY, maxP = Double.NEGATIVE_INFINITY;
        double maxQ = 1.0;
        for (int i = 0; i < n; i++) {
            ps[i] = pts.get(i).dirtyPricePer100();
            qs[i] = pts.get(i).totalDemand();
            minP = Math.min(minP, ps[i]);
            maxP = Math.max(maxP, ps[i]);
            maxQ = Math.max(maxQ, qs[i]);
        }
        StringBuilder svg = new StringBuilder();
        svg.append("<svg viewBox='0 0 540 240' width='100%' height='240'>");
        drawAxes(svg, 540, 240, 0.0, maxQ * 1.05,
                String.format(Locale.ROOT, "%.1f", minP),
                String.format(Locale.ROOT, "%.1f", maxP), "");
        svg.append(polyline(ps, qs, minP, maxP, 0.0, maxQ * 1.05, "#fbbf24"));
        if (clearing.status() == MarketClearingResult.Status.CLEARED) {
            double cx = mapX(clearing.clearingDirtyPricePer100(), minP, maxP);
            double cy = mapY(clearing.targetIssuanceSize(), 0.0, maxQ * 1.05);
            svg.append(String.format(Locale.ROOT,
                    "<line x1='52' y1='%.1f' x2='520' y2='%.1f' stroke='#34d399' stroke-dasharray='4,4' stroke-width='1.5'/>",
                    cy, cy));
            svg.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='5' fill='#34d399'/>", cx, cy));
            svg.append(String.format(Locale.ROOT,
                    "<text x='70' y='24' fill='#34d399' font-size='11'>Clearing P*=%.2f, Q*=%.0f, epsP=%.2f</text>",
                    clearing.clearingDirtyPricePer100(), clearing.targetIssuanceSize(), clearing.clearingPriceElasticity()));
        }
        svg.append("</svg>");
        return svg.toString();
    }

    private static String buildBenchmarkSvg(BenchmarkRunner.BenchmarkSummary bench) {
        double maxT = Math.max(1.0, bench.parThroughputBps());
        double w1 = 360.0 * (bench.naiveThroughputBps() / maxT);
        double w2 = 360.0 * (bench.seqThroughputBps() / maxT);
        double w3 = 360.0 * (bench.parThroughputBps() / maxT);
        return String.format(Locale.ROOT, """
                <svg viewBox='0 0 540 240' width='100%%' height='240'>
                  <text x='12' y='52' fill='#8fa1c7' font-size='12'>Naive Baseline</text>
                  <rect x='140' y='38' width='%.1f' height='22' rx='4' fill='#64748b'/>
                  <text x='%.1f' y='53' fill='#e6ecf8' font-size='11'>%,.0f /s</text>

                  <text x='12' y='112' fill='#8fa1c7' font-size='12'>Kernel (1 Thread)</text>
                  <rect x='140' y='98' width='%.1f' height='22' rx='4' fill='#38bdf8'/>
                  <text x='%.1f' y='113' fill='#e6ecf8' font-size='11'>%,.0f /s (%.1fx)</text>

                  <text x='12' y='172' fill='#8fa1c7' font-size='12'>Kernel (%d Threads)</text>
                  <rect x='140' y='158' width='%.1f' height='22' rx='4' fill='#34d399'/>
                  <text x='%.1f' y='173' fill='#e6ecf8' font-size='11'>%,.0f /s (%.1fx)</text>
                </svg>
                """,
                Math.max(4.0, w1), 146.0 + Math.max(4.0, w1), bench.naiveThroughputBps(),
                Math.max(4.0, w2), 146.0 + Math.max(4.0, w2), bench.seqThroughputBps(), bench.speedupSeqVsNaive(),
                bench.threads(), Math.max(4.0, w3), Math.min(430.0, 146.0 + Math.max(4.0, w3)),
                bench.parThroughputBps(), bench.speedupParVsNaive());
    }

    private static void drawAxes(
            StringBuilder svg, int w, int h, double minY, double maxY, String xStart, String xEnd, String unit) {
        svg.append("<line x1='52' y1='16' x2='52' y2='210' stroke='#2b3a67' stroke-width='1'/>");
        svg.append("<line x1='52' y1='210' x2='520' y2='210' stroke='#2b3a67' stroke-width='1'/>");
        svg.append(String.format(Locale.ROOT, "<text x='6' y='24' fill='#8fa1c7' font-size='10'>%.2f%s</text>", maxY, unit));
        svg.append(String.format(Locale.ROOT, "<text x='6' y='210' fill='#8fa1c7' font-size='10'>%.2f%s</text>", minY, unit));
        svg.append(String.format(Locale.ROOT, "<text x='52' y='228' fill='#8fa1c7' font-size='10'>%s</text>", xStart));
        svg.append(String.format(Locale.ROOT, "<text x='490' y='228' fill='#8fa1c7' font-size='10'>%s</text>", xEnd));
    }

    private static String polyline(double[] xs, double[] ys, double minX, double maxX, double minY, double maxY, String color) {
        StringBuilder sb = new StringBuilder("<polyline fill='none' stroke='").append(color).append("' stroke-width='2.2' points='");
        for (int i = 0; i < xs.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(String.format(Locale.ROOT, "%.1f,%.1f", mapX(xs[i], minX, maxX), mapY(ys[i], minY, maxY)));
        }
        sb.append("'/>");
        return sb.toString();
    }

    private static double mapX(double x, double minX, double maxX) {
        double span = Math.max(1e-9, maxX - minX);
        return 52.0 + ((x - minX) / span) * (520.0 - 52.0);
    }

    private static double mapY(double y, double minY, double maxY) {
        double span = Math.max(1e-9, maxY - minY);
        return 210.0 - ((y - minY) / span) * (210.0 - 16.0);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
