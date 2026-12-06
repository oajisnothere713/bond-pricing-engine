#!/usr/bin/env sh
set -eu

mkdir -p out/main out/test
find src -name "*.java" > out/sources_main.txt
javac --release 21 -Xlint:all -Werror -d out/main @out/sources_main.txt
find tests -name "*.java" > out/sources_test.txt
javac --release 21 -Xlint:all -Werror -cp out/main -d out/test @out/sources_test.txt

java -cp out/main:out/test com.yubi.bondpricing.AllTests
java -cp out/main com.yubi.bondpricing.cli.Main --mode=all --portfolio=data/sample_bonds.csv --curve=data/sample_curve.csv --bonds=100000 --out=report
