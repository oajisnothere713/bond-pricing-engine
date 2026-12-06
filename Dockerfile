# Multi-stage deterministic container with pinned JDK/JRE 21.0.6_7 Alpine tags
FROM eclipse-temurin:21.0.6_7-jdk-alpine AS builder
WORKDIR /app

COPY src ./src
COPY tests ./tests
COPY data ./data

RUN mkdir -p out/main out/test \
 && find src -name "*.java" > sources_main.txt \
 && javac --release 21 -Xlint:all -Werror -d out/main @sources_main.txt \
 && find tests -name "*.java" > sources_test.txt \
 && javac --release 21 -Xlint:all -Werror -cp out/main -d out/test @sources_test.txt \
 && jar --create --file app.jar --main-class com.yubi.bondpricing.cli.Main -C out/main .

FROM eclipse-temurin:21.0.6_7-jre-alpine AS runtime
WORKDIR /app

COPY --from=builder /app/app.jar ./app.jar
COPY --from=builder /app/out/test ./out/test
COPY --from=builder /app/data ./data
COPY run.sh ./run.sh
RUN chmod +x ./run.sh

CMD ["sh", "-c", "java -cp app.jar:out/test com.yubi.bondpricing.AllTests && java -jar app.jar --mode=all --portfolio=data/sample_bonds.csv --curve=data/sample_curve.csv --bonds=100000 --out=report"]
