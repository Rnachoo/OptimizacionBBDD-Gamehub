param(
    [string] $JdbcUrl,
    [switch] $ComprobarArchivos
)

$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
    throw 'Configura JAVA_HOME para que apunte a un JDK 21.'
}
$java = Join-Path $env:JAVA_HOME 'bin/java.exe'
$jar = Join-Path $PSScriptRoot 'target/msvc-ordenes-0.1.0-SNAPSHOT.jar'

foreach ($archivo in @($java, $jar)) {
    if (-not (Test-Path -LiteralPath $archivo -PathType Leaf)) {
        throw "Falta el archivo: $archivo"
    }
}

if ($ComprobarArchivos) {
    Write-Output 'Java 21 y el JAR de Órdenes están disponibles.'
    return
}

if ([string]::IsNullOrWhiteSpace($JdbcUrl)) {
    $JdbcUrl = $env:ORDENES_ORACLE_URL
}
if ([string]::IsNullOrWhiteSpace($JdbcUrl)) {
    $JdbcUrl = Read-Host 'URL JDBC de Oracle para GameHub'
}
if ([string]::IsNullOrWhiteSpace($JdbcUrl) -or $JdbcUrl.Trim() -notmatch '^jdbc:oracle:thin:@.+$') {
    throw 'Ingresa una URL JDBC Thin de Oracle para el esquema de desarrollo de GameHub.'
}

$usuario = Read-Host 'Usuario del esquema GameHub'
$clave = Read-Host 'Contraseña del usuario Oracle' -AsSecureString
if ([string]::IsNullOrWhiteSpace($usuario) -or $clave.Length -eq 0) {
    throw 'La conexión requiere el usuario del esquema y su contraseña.'
}

$nombres = @('ORDENES_ORACLE_URL', 'ORDENES_ORACLE_USER', 'ORDENES_ORACLE_PASSWORD')
$valoresPrevios = @{}
foreach ($nombre in $nombres) {
    $valoresPrevios[$nombre] = [Environment]::GetEnvironmentVariable($nombre, 'Process')
}

try {
    $env:ORDENES_ORACLE_URL = $JdbcUrl.Trim()
    $env:ORDENES_ORACLE_USER = $usuario.Trim()
    $env:ORDENES_ORACLE_PASSWORD = [System.Net.NetworkCredential]::new('', $clave).Password

    Write-Host 'Cuando el servicio termine de iniciar, abre http://localhost:8006/docs/swagger-ui.html'
    & $java -jar $jar --server.address=127.0.0.1 --server.port=8006
} finally {
    foreach ($nombre in $nombres) {
        [Environment]::SetEnvironmentVariable($nombre, $valoresPrevios[$nombre], 'Process')
    }
    $clave.Dispose()
}
