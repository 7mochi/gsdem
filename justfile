default:
    @just --list

check:
    ./gradlew check

test:
    ./gradlew test

spotless:
    ./gradlew spotlessApply

run *args:
    ./gradlew :cli:run --args="{{args}}"

cli:
    ./gradlew :cli:run

clean:
    ./gradlew clean
