.PHONY: build test bench run clean docker-run

JAVAC ?= javac
JAVA  ?= java
JAR   ?= jar

build:
	@mkdir -p out/main out/test
	@find src -name "*.java" > out/sources_main.txt
	@$(JAVAC) --release 21 -Xlint:all -Werror -d out/main @out/sources_main.txt
	@find tests -name "*.java" > out/sources_test.txt
	@$(JAVAC) --release 21 -Xlint:all -Werror -cp out/main -d out/test @out/sources_test.txt
	@$(JAR) --create --file out/app.jar --main-class com.yubi.bondpricing.cli.Main -C out/main .

test: build
	@$(JAVA) -cp out/main:out/test com.yubi.bondpricing.AllTests

bench: build
	@$(JAVA) -jar out/app.jar --mode=bench --bonds=100000

run: test
	@$(JAVA) -jar out/app.jar --mode=all --portfolio=data/sample_bonds.csv --curve=data/sample_curve.csv --bonds=100000 --out=report

docker-run:
	docker build -t yubi-bond-pricing . && docker run --rm yubi-bond-pricing

clean:
	@rm -rf out report
