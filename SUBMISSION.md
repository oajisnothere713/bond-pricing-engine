**Submission Header:** Problem 1 – High-Precision Bond Pricing Engine  
**Candidate Name:** Oaj Borwankar 
**Institution & Roll Identifier:** [Vellore Institute of Technology | 23BCY10275 ]  
**GitHub Repository Link:** https://github.com/oajisnothere713/bond-pricing-engine  
**Target Commit Hash:** [Exact 7-to-40 char SHA after final commit]  

## 1. Problem Definition
Institutional fixed-income platforms require a deterministic, high-throughput pricing engine that models complex term-sheet conventions—day-count fractions, holiday calendars, stubs, ex-dividend windows, step-ups, amortization, floating projections, and embedded options—while enforcing strict monetary conservation, arbitrage-free yield curves, and book-building price elasticity of demand.

## 2. Solution Approach with Use Case
From a debt-desk or primary-issuance perspective, a single command executes four stages:
1. **Market Validation:** Ingests sovereign zero rates and credit-rating spread curves into an immutable `MarketSnapshot`, rejecting non-monotone tenors or negative-discount arbitrage violations.
2. **Schedule & Valuation:** Builds exact schedules across `IN_MUMBAI`, `US_NY`, and `TARGET` calendars, computing clean/dirty/accrued prices, YTM, YTW, Z-spread, G-spread, Duration, Convexity, DV01, and 8-point Key-Rate Durations.
3. **Book-Building Clearing:** Evaluates multi-cohort investor demand for a target issue size (₹650 Cr AA-NCD), solving for clearing price, clearing yield, and price elasticity ($\varepsilon_P$).
4. **Verification & Reporting:** Runs 24 test suites (10,000+ randomized bonds, multi-regime curves, out-of-sample CSVs) plus a 100,000-bond stress benchmark, exporting `results.json` and `valuation_report.html`.

**Decision Trade-off:** Built in zero-dependency Java 21 (`BigDecimal` schedule accounting + primitive `double[]` solver kernels) rather than external quant libraries, eliminating dependency drift and JNI overhead while guaranteeing <15s reproducible Docker builds.

## 3. User Interface Design
Pairs a scriptable CLI (`Main`) with a standalone `valuation_report.html` dashboard using zero external CDNs. Four inline SVG panels render: (1) Sovereign vs. Credit term structures, (2) Price–Yield convexity curves, (3) Multi-cohort demand curves with clearing $(P^*, Q^*)$ and $\varepsilon_P$, and (4) Throughput speedups alongside a full valuation and Greeks table.

## 4. System Architecture & Technical Approach
- **O(1) Calendar & Day-Count Engine:** `SerialDate` uses Howard Hinnant's integer epoch-day math; `HolidayCalendar` caches 180 years of weekends and exchange holidays in an immutable `BitSet`. `DayCountConvention` implements `ACT/ACT ICMA` (quasi-coupon stub splitting), `ACT/ACT ISDA`, `ACT/365F`, `ACT/360`, `30/360 US`, and `30E/360`.
- **Precision & Solvers:** `ScheduleGenerator` computes `BigDecimal` (`DECIMAL128`, scale 12) flows for exact principal conservation. `FastBondKernel` extracts contiguous `double[]` arrays and uses Neumaier compensated summation inside a safeguarded Hybrid Newton-Raphson + Brent solver (`RootFinder`, tolerance `1e-11`).
- **Curves & Elasticity:** `YieldCurve` supports `LOG_LINEAR_DF`, `LINEAR_ZERO`, and Fritsch-Carlson `MONOTONE_CUBIC_ZERO`. `DemandModel` aggregates eligible logistic-yield cohorts $Q_k(y)=\frac{C_k}{1+e^{-\beta_k(y-y_{0,k})}}$, linking duration to analytic price elasticity $\varepsilon_P = -\frac{1}{D_{\text{mod}}}\frac{1}{Q}\frac{\partial Q}{\partial y}$.

## 5. Invariants, Concurrency & Edge Conditions
`BatchPricingEngine` partitions bonds into contiguous slices writing to disjoint `PricingResult[]` indices over immutable state—eliminating locks and guaranteeing bit-exact concurrency determinism.
- **Proven Invariants:** (1) Exact `BigDecimal` principal conservation; (2) $\text{Dirty} \equiv \text{Clean} + \text{Accrued}$ (including negative ex-dividend accrued); (3) $|P(\text{YTM}(P)) - P| \le 10^{-8}$; (4) Strict monotonicity; (5) Analytic Modified Duration & Convexity matching central finite differences ($<10^{-6}$); (6) Par-bond exactness at $y=c$; (7) $\varepsilon_P \le 0$ matching finite-difference elasticity; (8) Identical 1T vs. 16T SHA-256 digests.
- **Edge Cases:** Maturity valuation, $-4.5\%$ negative yields, $+55\%$ distressed yields, 100-year bonds (200 flows), Feb 29 EOM rules, arbitrage-violating curves, and undersubscribed clearing targets.

## 6. Empirical Benchmarks & Performance Metrics
Measured on Java 25.0.3 (`--release 21`, 16 hardware threads, warmed JVM, `val-date=2026-12-05`, 100,000 heterogeneous synthetic bonds):
- **Naive Baseline (`BigDecimal` + Bisection):** 2,353 bonds/s (est. 42,507 ms for 100k)
- **Optimized Kernel (1 Thread):** 49,765 bonds/s (2,009.4 ms; **21.2x** vs. Naive)
- **Optimized Parallel (16 Threads):** **168,644 bonds/s** (**593.0 ms**; **71.7x** vs. Naive, **3.39x** scaling)
- **Single-Bond Latency:** `p50 = 17.60 µs`, `p95 = 74.40 µs`, `p99 = 112.50 µs`, `p99.9 = 202.90 µs`
- **Memory & Determinism:** 1,160.36 MB heap delta; 1T vs. 16T SHA-256 identical (`08419e620d96520e...`); 24/24 tests passed.

## 7. Trade-Off Analysis & Scalability Limits
- **Trade-offs:** Allocating per-bond `PreparedFlows` `double[]` buffers trades modest short-lived GC churn for zero boxing in solver loops. Bulk sweeps omit 8-point KRD bumps (`computeRiskMeasures=false`) to maximize throughput.
- **10× Bottleneck & Remediation:** At 1M+ bonds, per-bond `List<CashFlow>` and `BigDecimal` allocation dominates GC overhead. Remediation: pool thread-local primitive `PreparedFlows` buffers and flatten schedules into Structure-of-Arrays (SoA) blocks for Vector API (`jdk.incubator.vector`) SIMD discounting.

## 8. AI Assistance Audit Log (Mandatory)
- **Tools Used:** Gemini (planning and code generation inside Antigravity IDE).
- **Diagnosed AI Bugs & Fixes:**
  1. *Yield-to-Worst Strike Double-Counting:* In `BondPricer.computeYieldToWorst`, the initial loop omitted `break` when `cf.accrualEndDay() == opt.exerciseEpochDay()`, causing execution to fall into the next period's partial-accrual branch and add `strikePricePer100` twice. Caught by `GoldenParityTests`; fixed by breaking immediately on exact call-date matches.
  2. *Arbitrage Gate Over-Rejection:* `YieldCurve.validateArbitrageFree` initially enforced `DF <= 1.5`, rejecting valid `-4.5%` negative-rate curves (`DF(10) = 1.568`). Fixed to `DF <= exp(-MIN_FORWARD_RATE * t) * 1.001`.
