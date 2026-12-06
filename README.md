# High-Precision Bond Pricing & Price Elasticity Engine

A deterministic, zero-dependency **Java 21** fixed-income valuation, risk analytics, and primary-issuance demand-elasticity engine engineered for the **Yubi Engineering Campus Challenge (Problem 1)**.

## Architectural Execution Flow


Market CSV / Curve ──▶ Arbitrage-Validated YieldCurve & Immutable MarketSnapshot
                                          │
Bond Term Sheets   ──▶ SerialDate (O(1)) + HolidayCalendar (BitSet) + 6 Day-Count Engines
                                          │
                                          ▼
                       ScheduleGenerator (Fixed, Zero, Step-Up, Amortizing, FRN, Call/Put)
                                          │
                                          ▼
                       FastBondKernel (Neumaier Summation + Hybrid Newton-Brent YTM/Z-Spread)
                                          │
                       ┌──────────────────┴──────────────────┐
                       ▼                                     ▼
        BatchPricingEngine (Lock-Free)         DemandModel & MarketClearingSolver
      (161k+ bonds/sec, Bit-Exact SHA256)     (Price Elasticity εP & Book Clearing)
                       │                                     │
                       └──────────────────┬──────────────────┘
                                          ▼
                         CLI Summary + report/results.json + report/valuation_report.html


## Repository Structure

```text
bond-pricing-engine/
├── README.md          # Architectural flow & one-command execution guide
├── SUBMISSION.md      # Technical engineering write-up (<= 800 words, 8 required sections)
├── Dockerfile         # Pinned multi-stage Temurin JDK/JRE 21 container
├── Makefile           # make run | test | bench | docker-run
├── run.sh / run.ps1   # One-command build, test, and benchmark scripts
├── data/              # Sample portfolio (sample_bonds.csv) & G-Sec zero curve (sample_curve.csv)
├── src/               # Modular Java 21 source packages (calendar, conventions, domain, schedule, curve, pricing, elasticity, engine, cli)
└── tests/             # Golden parity, adversarial edge-case, and 10,000-bond property invariant suites
```

## One-Command Execution (< 15 Seconds End-to-End)

### Option 1: Docker (Recommended for Reproducible Container Evaluation)
```bash
docker build -t yubi-bond-pricing . && docker run --rm yubi-bond-pricing
```

### Option 2: Linux / macOS (`make` or `sh`)
```bash
make run
# or:
./run.sh
```

### Option 3: Windows PowerShell
```powershell
.\run.ps1
```

## Custom CLI Options
After building (`make build`), run against external datasets or custom stress sizes:
```bash
java -jar out/app.jar --mode=all --portfolio=data/sample_bonds.csv --curve=data/sample_curve.csv --bonds=100000 --val-date=2026-12-05 --out=report
```
- `--mode=all|price|elasticity|bench`
- `--portfolio=<path-to-csv>`
- `--curve=<path-to-csv>`
- `--bonds=<synthetic-stress-count>`
- `--out=<artifact-directory>` (writes `results.json` and standalone `valuation_report.html`)
