#!/usr/bin/env bash
# Runs JMH benchmarks of the engine. Arguments are passed on to JMH, for example:
#   scripts/benchmark.sh RoutingBenchmark -p stations=300 -prof gc
# Without arguments every benchmark runs, which takes a long time. Close other programs first.
set -euo pipefail
cd "$(dirname "$0")/../backend"
./mvnw -B -q -Pbenchmark test-compile dependency:build-classpath -Dmdep.outputFile=target/benchmark/classpath
classpath="target/benchmark/test-classes:target/benchmark/classes:$(cat target/benchmark/classpath)"
exec java -cp "$classpath" "${BENCHMARK_MAIN:-org.openjdk.jmh.Main}" "$@"
