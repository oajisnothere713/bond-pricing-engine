package com.yubi.bondpricing.cli;

import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.elasticity.DemandModel;
import com.yubi.bondpricing.elasticity.MarketClearingResult;
import com.yubi.bondpricing.elasticity.MarketClearingSolver;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Single-command CLI entrypoint executing valuation, price-elasticity book-building,
 * 100k stress benchmark, and JSON/HTML artifact generation.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws IOException {
        String mode = "all";
        Path portfolioPath = null;
        Path curvePath = null;
        Path outDir = Path.of("report");
        int benchBonds = 100_000;
        int valuationDay = SerialDate.parse("2026-12-05");

        for (String arg : args) {
            if (arg.startsWith("--mode=")) {
                mode = arg.substring("--mode=".length()).trim().toLowerCase(Locale.ROOT);
            } else if (arg.startsWith("--portfolio=")) {
                portfolioPath = Path.of(arg.substring("--portfolio=".length()).trim());
            } else if (arg.startsWith("--curve=")) {
                curvePath = Path.of(arg.substring("--curve=".length()).trim());
            } else if (arg.startsWith("--out=")) {
                outDir = Path.of(arg.substring("--out=".length()).trim());
            } else if (arg.startsWith("--bonds=")) {
                benchBonds = Integer.parseInt(arg.substring("--bonds=".length()).trim());
            } else if (arg.startsWith("--val-date=")) {
                valuationDay = SerialDate.parse(arg.substring("--val-date=".length()).trim());
            }
        }

        MarketSnapshot market = MarketSnapshot.defaultIndianMarket(valuationDay);
        if (curvePath != null && Files.exists(curvePath)) {
            YieldCurve customRf = SampleDataGenerator.loadCurveCsv(curvePath);
            market = market.withBumpedRiskFree(customRf);
        }

        List<BondSpec> portfolio = (portfolioPath != null && Files.exists(portfolioPath))
                ? SampleDataGenerator.loadPortfolioCsv(portfolioPath)
                : SampleDataGenerator.samplePortfolio(valuationDay);

        System.out.println("====================================================================================");
        System.out.println(" YUBI HIGH-PRECISION BOND PRICING & ELASTICITY ENGINE (Valuation Date: "
                + SerialDate.format(valuationDay) + ")");
        System.out.println("====================================================================================");

        List<PricingResult> results = new ArrayList<>(portfolio.size());
        if (mode.equals("all") || mode.equals("price") || mode.equals("elasticity")) {
            for (BondSpec spec : portfolio) {
                results.add(BondPricer.price(spec, market, true));
            }
            printValuationTable(portfolio, results);
        }

        MarketClearingResult clearing = null;
        if (mode.equals("all") || mode.equals("elasticity")) {
            BondSpec targetBond = portfolio.size() > 1 ? portfolio.get(1) : portfolio.get(0);
            PricingResult fair = results.get(portfolio.size() > 1 ? 1 : 0);
            DemandModel demand = DemandModel.defaultInstitutionalAndWealth(fair.ytm());
            clearing = MarketClearingSolver.solve(targetBond, market, demand, 650.0);
            printElasticityReport(clearing);
        }

        BenchmarkRunner.BenchmarkSummary bench = null;
        if (mode.equals("all") || mode.equals("bench")) {
            bench = BenchmarkRunner.run(benchBonds, valuationDay, market);
            printBenchmarkReport(bench);
        }

        if (mode.equals("all") && clearing != null && bench != null) {
            Files.createDirectories(outDir);
            Path jsonPath = outDir.resolve("results.json");
            Path htmlPath = outDir.resolve("valuation_report.html");
            writeJsonSummary(jsonPath, portfolio, results, clearing, bench);
            HtmlReportGenerator.writeReport(htmlPath, portfolio, results, market, clearing, bench);
            System.out.println("Artifacts written: " + jsonPath + " and " + htmlPath);
        }
    }

    private static void printValuationTable(List<BondSpec> portfolio, List<PricingResult> results) {
        System.out.println("\n[1] PORTFOLIO VALUATION & RISK GREEKS");
        System.out.printf(Locale.ROOT,
                "%-22s %-13s %-9s %9s %9s %8s %7s %7s %7s %7s%n",
                "BondID", "Type", "Rating", "Dirty", "Clean", "Accrued", "YTM%", "YTW%", "ModDur", "ZSprd");
        System.out.println("-".repeat(102));
        for (int i = 0; i < portfolio.size(); i++) {
            BondSpec b = portfolio.get(i);
            PricingResult r = results.get(i);
            System.out.printf(Locale.ROOT,
                    "%-22s %-13s %-9s %9.4f %9.4f %8.4f %7.3f %7.3f %7.3f %7.1f%n",
                    b.bondId(), b.bondType(), b.creditRating(),
                    r.dirtyPricePer100(), r.cleanPricePer100(), r.accruedInterestPer100(),
                    r.ytm() * 100.0, r.yieldToWorst() * 100.0, r.modifiedDuration(), r.zSpreadBps());
        }
    }

    private static void printElasticityReport(MarketClearingResult c) {
        System.out.println("\n[2] PRIMARY ISSUANCE DEMAND & PRICE ELASTICITY ANALYSIS (" + c.bondId() + ")");
        System.out.printf(Locale.ROOT,
                "Status: %s | Target Size: %.1f Cr | Max Eligible Cap: %.1f Cr | Fair-Value Sub Ratio: %.2fx%n",
                c.status(), c.targetIssuanceSize(), c.maxEligibleCapacity(), c.subscriptionRatioAtFairValue());
        if (c.status() == MarketClearingResult.Status.CLEARED) {
            System.out.printf(Locale.ROOT,
                    "Clearing Dirty/Clean: %.4f / %.4f | Clearing Yield: %.4f%% | Z-Spread: %.1f bps%n",
                    c.clearingDirtyPricePer100(), c.clearingCleanPricePer100(),
                    c.clearingYield() * 100.0, c.clearingZSpreadBps());
            System.out.printf(Locale.ROOT,
                    "Price Elasticity (eps_P): %.4f [%s]%n",
                    c.clearingPriceElasticity(), c.elasticityRegime());
            for (Map.Entry<String, Double> e : c.cohortAllocations().entrySet()) {
                System.out.printf(Locale.ROOT, "  - %-28s : %7.2f Cr%n", e.getKey(), e.getValue());
            }
        }
    }

    private static void printBenchmarkReport(BenchmarkRunner.BenchmarkSummary b) {
        System.out.println("\n[3] EMPIRICAL STRESS BENCHMARK (" + b.bondCount() + " heterogeneous bonds)");
        System.out.printf(Locale.ROOT, "Naive Baseline (BigDecimal+Bisection): %,.0f bonds/s (est. %.1f ms for %d)%n",
                b.naiveThroughputBps(), b.naiveTotalMsEstimated(), b.bondCount());
        System.out.printf(Locale.ROOT, "Optimized Kernel (1 Thread)          : %,.0f bonds/s (%.2f ms, %.1fx speedup)%n",
                b.seqThroughputBps(), b.seqTimeMs(), b.speedupSeqVsNaive());
        System.out.printf(Locale.ROOT, "Optimized Parallel (%2d Threads)      : %,.0f bonds/s (%.2f ms, %.1fx vs Naive, %.2fx scaling)%n",
                b.threads(), b.parThroughputBps(), b.parTimeMs(), b.speedupParVsNaive(), b.speedupParVsSeq());
        System.out.printf(Locale.ROOT, "Single-Bond Latency (us)             : p50=%.2f | p95=%.2f | p99=%.2f | p99.9=%.2f%n",
                b.p50LatencyUs(), b.p95LatencyUs(), b.p99LatencyUs(), b.p999LatencyUs());
        System.out.printf(Locale.ROOT, "Memory Delta: %.2f MB | Bitwise Determinism (1T == MT): %s (%s)%n",
                b.heapDeltaMb(), b.bitwiseDeterministic(), b.sha256Parallel().substring(0, 16) + "...");
    }

    private static void writeJsonSummary(
            Path path,
            List<BondSpec> portfolio,
            List<PricingResult> results,
            MarketClearingResult c,
            BenchmarkRunner.BenchmarkSummary b) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append(String.format(Locale.ROOT,
                "  \"benchmark\": {\"bonds\": %d, \"threads\": %d, \"naiveBps\": %.2f, \"seqBps\": %.2f, \"parBps\": %.2f, "
                        + "\"speedupVsNaive\": %.2f, \"p50Us\": %.3f, \"p95Us\": %.3f, \"p99Us\": %.3f, \"p999Us\": %.3f, "
                        + "\"bitwiseDeterministic\": %s, \"sha256\": \"%s\"},\n",
                b.bondCount(), b.threads(), b.naiveThroughputBps(), b.seqThroughputBps(), b.parThroughputBps(),
                b.speedupParVsNaive(), b.p50LatencyUs(), b.p95LatencyUs(), b.p99LatencyUs(), b.p999LatencyUs(),
                b.bitwiseDeterministic(), b.sha256Parallel()));
        sb.append(String.format(Locale.ROOT,
                "  \"clearing\": {\"bondId\": \"%s\", \"status\": \"%s\", \"clearingDirty\": %.6f, \"clearingYield\": %.6f, \"priceElasticity\": %.6f},\n",
                c.bondId(), c.status(), c.clearingDirtyPricePer100(), c.clearingYield(), c.clearingPriceElasticity()));
        sb.append("  \"portfolio\": [\n");
        for (int i = 0; i < portfolio.size(); i++) {
            PricingResult r = results.get(i);
            sb.append(String.format(Locale.ROOT,
                    "    {\"bondId\": \"%s\", \"dirty\": %.6f, \"clean\": %.6f, \"accrued\": %.6f, \"ytm\": %.6f, \"modDur\": %.6f, \"convexity\": %.6f}%s%n",
                    r.bondId(), r.dirtyPricePer100(), r.cleanPricePer100(), r.accruedInterestPer100(),
                    r.ytm(), r.modifiedDuration(), r.convexity(),
                    (i + 1 < portfolio.size()) ? "," : ""));
        }
        sb.append("  ]\n}\n");
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }
}
