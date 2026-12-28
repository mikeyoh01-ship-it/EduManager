"""Check the aggregate renewal report in a disposable PostgreSQL instance."""
import argparse
from pathlib import Path
import subprocess
import time


REPORT = Path(__file__).resolve().parents[1] / "check-renewal-delivery.sql"
SETUP = """
CREATE SCHEMA edu;
CREATE TABLE edu.platform_contract (id int, owner_id int, end_date date, status text);
CREATE TABLE edu.task (platform_contract_id int, owner_id int, renewal_end_date date,
    renewal_lead_days int, due_date date, status text, task_type text);
"""
FIXTURES = """
INSERT INTO edu.platform_contract VALUES
    (1,10,current_date+60,NULL), (2,20,current_date+30,'ACTIVE'),
    (3,30,current_date+7,'ACTIVE'), (4,NULL,current_date,'ACTIVE'),
    (5,10,current_date+61,'ACTIVE'), (6,10,current_date-1,'ACTIVE'),
    (7,10,current_date,' canceled '), (8,10,current_date,'계약 해지'),
    (9,10,NULL,'ACTIVE');
INSERT INTO edu.task
SELECT id, owner, current_date+offset_days, lead, current_date+offset_days-lead+shift,
       state, 'PLATFORM_RENEWAL_NOTICE'
FROM (VALUES
    (1,10,60,60,0,'PLANNED'),
    (2,10,30,60,0,'COMPLETED'), (2,10,30,30,0,'IN_PROGRESS'),
    (3,30,8,60,0,'PLANNED'), (3,30,7,30,1,'PLANNED'), (3,30,7,7,0,'UNKNOWN'),
    (4,NULL,0,60,0,'PLANNED'), (4,NULL,0,30,0,'CANCELLED')
) AS f(id,owner,offset_days,lead,shift,state);
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db-image", default="eduops-db-noble:review-1228",
                        choices=("eduops-db-noble:review-1228", "postgres:17-bookworm"))
    args = parser.parse_args()
    container = subprocess.check_output([
        "docker", "run", "--rm", "--pull=never", "--network", "none", "-d",
        "-e", "POSTGRES_HOST_AUTH_METHOD=trust", args.db_image,
        "postgres", "-c", "listen_addresses="
    ], text=True).strip()
    try:
        def sql(statement):
            return subprocess.check_output(
                ["docker", "exec", "-i", container, "psql", "-XqAt", "-v", "ON_ERROR_STOP=1",
                 "-U", "postgres", "-d", "postgres"],
                input=statement.encode(), timeout=30).decode().splitlines()

        for _ in range(60):
            if subprocess.run(["docker", "exec", container, "sh", "-c",
                               'test "$(cat /proc/1/comm)" = postgres && pg_isready -q -U postgres']).returncode == 0:
                break
            time.sleep(1)
        else:
            raise RuntimeError("PostgreSQL startup timed out")
        sql(SETUP)
        report = REPORT.read_text(encoding="utf-8")
        for fixtures, expected in [
            ("", [f"{days}|0|0|0|0|0|0|0|0" for days in (60, 30, 7)]),
            (FIXTURES, ["60|4|1|1|1|1|0|0|0", "30|3|0|0|0|0|1|1|1", "7|2|1|0|1|0|0|0|0"]),
        ]:
            rows = sql("SET TIME ZONE 'Asia/Seoul';" + fixtures +
                       "BEGIN READ ONLY; SELECT current_date; SET LOCAL TIME ZONE 'UTC';" + report + "COMMIT;")
            if rows[1:] != [rows[0] + "|" + entry for entry in expected]:
                raise RuntimeError(f"Unexpected synthetic report: {rows}")
        print("Empty and populated renewal reports passed in read-only transactions.")
    finally:
        subprocess.run(["docker", "stop", "-t", "3", container], check=True)


if __name__ == "__main__":
    main()
