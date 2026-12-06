package com.yubi.bondpricing.engine;

import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Lock-free concurrent batch valuation engine.
 * Partitions bonds into contiguous slices writing to disjoint indices of a pre-allocated
 * PricingResult[] array, ensuring bit-for-bit identical results regardless of thread count.
 */
public final class BatchPricingEngine {
    private static final int CHUNK_SIZE = 256;

    private BatchPricingEngine() {}

    public static PricingResult[] priceSequential(
            List<BondSpec> bonds, MarketSnapshot market, boolean computeRiskMeasures) {
        PricingResult[] results = new PricingResult[bonds.size()];
        for (int i = 0; i < bonds.size(); i++) {
            results[i] = BondPricer.price(bonds.get(i), market, computeRiskMeasures);
        }
        return results;
    }

    public static PricingResult[] priceParallel(
            List<BondSpec> bonds, MarketSnapshot market, boolean computeRiskMeasures, int threads) {
        int n = bonds.size();
        if (threads <= 1 || n < CHUNK_SIZE) {
            return priceSequential(bonds, market, computeRiskMeasures);
        }
        PricingResult[] results = new PricingResult[n];
        int workers = Math.min(threads, Math.max(1, (n + CHUNK_SIZE - 1) / CHUNK_SIZE));
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            int sliceSize = Math.max(CHUNK_SIZE, (n + workers * 4 - 1) / (workers * 4));
            for (int start = 0; start < n; start += sliceSize) {
                final int s = start;
                final int e = Math.min(n, start + sliceSize);
                tasks.add(() -> {
                    for (int i = s; i < e; i++) {
                        results[i] = BondPricer.price(bonds.get(i), market, computeRiskMeasures);
                    }
                    return null;
                });
            }
            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get();
            }
            return results;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Batch pricing interrupted", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Batch pricing failed", ex.getCause());
        } finally {
            pool.shutdownNow();
        }
    }
}
