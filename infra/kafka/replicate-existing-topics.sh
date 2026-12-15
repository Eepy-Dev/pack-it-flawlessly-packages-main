#!/usr/bin/env bash
set -euo pipefail

brokers="kafka:29092,kafka2:29092,kafka3:29092"
broker_count=3
topics_file="/tmp/packit-topics-to-move.json"
reassignment_file="/tmp/packit-reassignment.json"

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

printf '{"version":1,"partitions":[' > "${reassignment_file}"
separator=""
for topic in "${topics[@]}"; do
  mapfile -t partitions < <(kafka-topics --bootstrap-server "${brokers}" --describe --topic "${topic}" \
    | awk '{ for (i = 1; i <= NF; i++) if ($i == "Partition:") { print $(i + 1); break } }')
  for partition in "${partitions[@]}"; do
    first=$((partition % broker_count + 1))
    second=$(((partition + 1) % broker_count + 1))
    third=$(((partition + 2) % broker_count + 1))
    printf '%s{"topic":"%s","partition":%s,"replicas":[%s,%s,%s]}' \
      "${separator}" "${topic}" "${partition}" "${first}" "${second}" "${third}" >> "${reassignment_file}"
    separator=","
  done
done
printf ']}\n' >> "${reassignment_file}"

if ! grep -q '"replicas":\[[0-9],[0-9],[0-9]\]' "${reassignment_file}"; then
  cat "${reassignment_file}"
  echo "No Pack-It partition assignments were generated." >&2
  exit 1
fi

echo "Applying explicit RF3 assignments across brokers 1, 2 and 3 for: ${topics[*]}"
kafka-reassign-partitions \
  --bootstrap-server "${brokers}" \
  --reassignment-json-file "${reassignment_file}" \
  --execute

completed=0
for attempt in $(seq 1 120); do
  verification="$(kafka-reassign-partitions \
    --bootstrap-server "${brokers}" \
    --reassignment-json-file "${reassignment_file}" \
    --verify 2>&1)" || {
      printf '%s\n' "${verification}"
      exit 1
    }
  printf '%s\n' "${verification}"
  if grep -qi 'failed' <<< "${verification}"; then
    echo "Kafka reported a failed replication reassignment." >&2
    exit 1
  fi
  if ! grep -qiE 'still in progress|is in progress' <<< "${verification}"; then
    completed=1
    break
  fi
  sleep 3
done

if [[ "${completed}" -ne 1 ]]; then
  echo "Kafka replication reassignment did not finish within 6 minutes." >&2
  exit 1
fi

for topic in "${topics[@]}"; do
  invalid="$(kafka-topics --bootstrap-server "${brokers}" --describe --topic "${topic}" \
    | awk '{ for (i = 1; i <= NF; i++) if ($i == "Partition:") { count = split($(i + 5), replicas, ","); if (count != 3) print; break } }')"
  if [[ -n "${invalid}" ]]; then
    printf '%s\n' "${invalid}"
    echo "Topic ${topic} does not have exactly three replicas on every partition." >&2
    exit 1
  fi
done

echo "Verified RF3 on every partition of the existing Pack-It topics."
