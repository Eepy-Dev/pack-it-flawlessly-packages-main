#!/usr/bin/env bash
set -euo pipefail

brokers="kafka:29092,kafka2:29092,kafka3:29092"
broker_ids="1,2,3"
topics_file="/tmp/packit-topics-to-move.json"
reassignment_file="/tmp/packit-reassignment.json"
generated_file="/tmp/packit-reassignment-output.txt"

echo "Waiting for the three-broker Kafka cluster at ${brokers}."
for attempt in $(seq 1 60); do
  if kafka-broker-api-versions --bootstrap-server "${brokers}" >/dev/null 2>&1; then
    break
  fi
  if [[ "${attempt}" -eq 60 ]]; then
    echo "Kafka did not become reachable within 5 minutes." >&2
    exit 1
  fi
  sleep 5
done

mapfile -t topics < <(kafka-topics --bootstrap-server "${brokers}" --list | grep '^packit\.' || true)
if [[ "${#topics[@]}" -eq 0 ]]; then
  echo "No existing Pack-It topics to replicate; newly created topics use RF3."
  exit 0
fi

printf '{"version":1,"topics":[' > "${topics_file}"
separator=""
for topic in "${topics[@]}"; do
  printf '%s{"topic":"%s"}' "${separator}" "${topic}" >> "${topics_file}"
  separator="," 
done
printf ']}\n' >> "${topics_file}"

echo "Generating RF3 assignment for existing Pack-It topics: ${topics[*]}"
kafka-reassign-partitions \
  --bootstrap-server "${brokers}" \
  --topics-to-move-json-file "${topics_file}" \
  --broker-list "${broker_ids}" \
  --generate > "${generated_file}"

awk '/Proposed partition reassignment configuration/ { getline; print; exit }' "${generated_file}" > "${reassignment_file}"
if [[ ! -s "${reassignment_file}" ]]; then
  cat "${generated_file}"
  echo "Kafka did not return a proposed partition assignment." >&2
  exit 1
fi

echo "Applying the RF3 reassignment without deleting existing topic data."
kafka-reassign-partitions \
  --bootstrap-server "${brokers}" \
  --reassignment-json-file "${reassignment_file}" \
  --execute

for attempt in $(seq 1 120); do
  verification="$(kafka-reassign-partitions \
    --bootstrap-server "${brokers}" \
    --reassignment-json-file "${reassignment_file}" \
    --verify 2>&1)" || {
      printf '%s\n' "${verification}"
      exit 1
    }
  printf '%s\n' "${verification}"
  if ! grep -qiE 'still in progress|is in progress' <<< "${verification}"; then
    echo "Existing Pack-It topics now use the three-broker RF3 assignment."
    exit 0
  fi
  sleep 3
done

echo "Kafka replication reassignment did not finish within 6 minutes." >&2
exit 1
