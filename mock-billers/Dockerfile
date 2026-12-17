# Mock billers: ElectroCo, AquaCo and TopUpNet from ONE image (the biller is chosen by the command).
# Build context is the repository root (see docker-compose.yml):
#   docker build -f mock-billers/Dockerfile -t paylink-mock-billers .
# Only the JDK is needed (no framework, no Maven), so the image builds in seconds.

# --- Build stage ---
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY src/main/java/com/paylnk/paylink/biller/support/MiniJson.java com/paylnk/paylink/biller/support/MiniJson.java
COPY src/test/java/com/paylnk/paylink/mockbillers com/paylnk/paylink/mockbillers
RUN mkdir /out && javac -d /out $(find . -name '*.java')

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --no-create-home mock
COPY --from=build /out /app
USER mock

ENTRYPOINT ["java", "-cp", "/app", "com.paylnk.paylink.mockbillers.MockBillersMain"]