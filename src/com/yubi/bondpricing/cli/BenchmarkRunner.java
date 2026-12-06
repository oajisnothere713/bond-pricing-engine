package com.yubi.bondpricing.cli;

import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.engine.BatchPricingEngine;
import com.yubi.bondpricing.engine.NaiveBaselinePricer;
import com.yubi.bondpricing.engine.ResultHasher;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;

import java.util.Arrays;
import java.util.List;

/**
 * Warmed-up micro- and macro-benchmark harness measuring throughput, latency percentiles,
 * speedup vs. naive baseline, heap delta, and single- vs. multi-thread bitwise determinism.
 */
public final class BenchmarkRunner {
    private BenchmarkRunner() {}

    public record BenchmarkSummary(
            int bondCount,
            int threads,
            int naiveSampleCount,
            double naiveThroughputBps,
            double naiveTotalMsEstimated,
            double seqThroughputBps,
            double seqTimeMs,
            double parThroughputBps,
            double parTimeMs,
            double speedupParVsNaive,
            double speedupSeqVsNaive,
            double speedupParVsSeq,
            double p50LatencyUs,
            double p95LatencyUs,
            double p99LatencyUs,
            double p999LatencyUs,
            double heapDeltaMb,
            String sha256Sequential,
            String sha256Parallel,
            boolean bitwiseDeterministic
    ) {}

    public static BenchmarkSummary run(int bondCount, int valuationDay, MarketSnapshot market) {
        int threads = Math.max(2, Runtime.getRuntime().availableProcessors());
        List<BondSpec> portfolio = SampleDataGenerator.generateSyntheticPortfolio(bondCount, valuationDay, 42L);
        List<BondSpec> warmup = portfolio.subList(0, Math.min(2000, portfolio.size()));

        // Warm up JIT C2 compiler across both fast and naive paths
        BatchPricingEngine.priceSequential(warmup, market, false);
        BatchPricingEngine.priceParallel(warmup, market, false, threads);
        NaiveBaselinePricer.priceBatch(portfolio.subList(0, Math.min(300, portfolio.size())), market);

        // 1. Naive baseline measurement on subset (2,000 bonds) for exact reference comparison
        int naiveSample = Math.min(2000, bondCount);
        List<BondSpec> naiveSlice = portfolio.subList(0, naiveSample);
        long t0 = System.nanoTime();
        PricingResult[] naiveOut = NaiveBaselinePricer.priceBatch(naiveSlice, market);
        long t1 = System.nanoTime();
        if (naiveOut.length == 0) {
            throw new IllegalStateException();
        }
        double naiveSec = (t1 - t0) / 1e9;
        double naiveThroughput = naiveSample / Math.max(naiveSec, 1e-9);
        double naiveEstMs = (bondCount / naiveThroughput) * 1000.0;

        // 2. Optimized sequential full batch
        long s0 = System.nanoTime();
        PricingResult[] seqOut = BatchPricingEngine.priceSequential(portfolio, market, false);
        long s1 = System.nanoTime();
        double seqMs = (s1 - s0) / 1e6;
        double seqThroughput = bondCount / ((s1 - s0) / 1e9);

        // 3. Optimized parallel full batch + memory measurement
        Runtime rt = Runtime.getRuntime();
        System.gc();
        long memBefore = rt.totalMemory() - rt.freeMemory();
        long p0 = System.nanoTime();
        PricingResult[] parOut = BatchPricingEngine.priceParallel(portfolio, market, false, threads);
        long p1 = System.nanoTime();
        long memAfter = rt.totalMemory() - rt.freeMemory();
        double parMs = (p1 - p0) / 1e6;
        double parThroughput = bondCount / ((p1 - p0) / 1e9);
        double heapDeltaMb = Math.max(0.0, (memAfter - memBefore) / (1024.0 * 1024.0));

        // 4. Bitwise determinism SHA-256 verification
        String shaSeq = ResultHasher.sha256(seqOut);
        String shaPar = ResultHasher.sha256(parOut);
        boolean deterministic = shaSeq.equals(shaPar);

        // 5. Individual single-bond latency percentiles over 5,000 calls
        int latSamples = Math.min(5000, bondCount);
        long[] latenciesNs = new long[latSamples];
        for (int i = 0; i < latSamples; i++) {
            BondSpec b = portfolio.get(i);
            long ls = System.nanoTime();
            PricingResult r = BondPricer.price(b, market, false);
            long le = System.nanoTime();
            if (!r.converged() && r.dirtyPricePer100() < 0) {
                throw new IllegalStateException();
            }
            latenciesNs[i] = le - ls;
        }
        Arrays.sort(latenciesNs);

        double p50 = latenciesNs[(int) (0.50 * latSamples)] / 1000.0;
        double p95 = latenciesNs[(int) (0.95 * latSamples)] / 1000.0;
        double p99 = latenciesNs[(int) (0.99 * latSamples)] / 1000.0;
        double p999 = latenciesNs[Math.min(latSamples - 1, (int) (0.999 * latSamples))] / 1000.0;

        return new BenchmarkSummary(
                bondCount,
                threads,
                naiveSample,
                naiveThroughput,
                naiveEstMs,
                seqThroughput,
                seqMs,
                parThroughput,
                parMs,
                parThroughput / naiveThroughput,
                seqThroughput / naiveThroughput,
                parThroughput / seqThroughput,
                p50,
                p95,
                p99,
                p999,
                heapDeltaMb,
                shaSeq,
                shaPar,
                deterministic);
    }
}
