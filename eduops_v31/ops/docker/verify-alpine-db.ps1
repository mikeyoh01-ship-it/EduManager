# Synthetic data only. Share the backup repository, never the PostgreSQL data volume.
param([string]$TargetImage = 'eduops-db:alpine-review-1216')
$ErrorActionPreference = 'Stop'
$d = $PSScriptRoot
$tag=$TargetImage
$store=docker run --pull=never --rm -d --network none -v /drill --entrypoint sleep eduops-restic:review-v51-1215 900
if ($LASTEXITCODE) {throw 'Isolated database recovery drill failed.'}
try {
$opts=@('run','--pull=never','--rm','--network','none','--volumes-from',$store,'-v',"${d}/recovery:/check:ro",'-v',"${d}/pgbackrest.conf.example:/template.conf:ro",'--entrypoint','bash',$tag,'-ec')
$test=@'
bash /check/db.sh prepare
gosu postgres psql -U postgres -v ON_ERROR_STOP=1 -d eduops_test -c 'CREATE SCHEMA edu; CREATE TABLE edu.payment(amount numeric,paid_at timestamptz); CREATE TABLE edu.attachment(id int); INSERT INTO edu.attachment VALUES (1);'
bash /check/db.sh backup
bash /check/db.sh point
gosu postgres pg_ctl -D /var/lib/postgresql/data -w stop
'@
docker @opts $test.Replace("`r",'')
if ($LASTEXITCODE) {throw 'Isolated database recovery drill failed.'}
docker @opts 'bash /check/db.sh restore'
if ($LASTEXITCODE) {throw 'Isolated database recovery drill failed.'}
} finally {docker stop -t 1 $store | Out-Null}
