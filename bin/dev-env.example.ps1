# Copy to dev-env.local.ps1 and fill in distinct secrets before sourcing it.
# Reuse this file for subsequent runs of the same demo database.
$env:DB_PASSWORD = '<set-local-postgres-password>'
$env:REDIS_PASSWORD = '<set-local-redis-password>'
$env:JWT_SECRET = '<set-random-signing-secret-at-least-32-characters>'
$env:EXT_DB_PASSWORD = '<set-local-exception-db-password>'
$env:SUPPLY_DB_PASSWORD = '<set-local-supply-db-password>'

$env:DB_USER = 'postgres'
$env:DB_PORT = '15432'
$env:REDIS_PORT = '16379'
$env:EXT_DB_PORT = $env:DB_PORT
$env:SUPPLY_DB_PORT = $env:DB_PORT

# Optional. Enable only when you start the corresponding feature.
# $env:EXT_MQ_PASSWORD = '<set-local-rabbitmq-password>'
# $env:AGENT_MODEL_URL = 'https://example.com/v1/chat/completions'
# $env:AGENT_MODEL_NAME = '<model-name>'
# $env:AGENT_MODEL_KEY = '<provider-api-key>'
