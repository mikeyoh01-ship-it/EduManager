package kr.co.eduinsoft.eduops.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "eduops")
public class EduOpsProperties {

    private Security security = new Security();
    private Grid grid = new Grid();
    private Bao bao = new Bao();
    private Clamav clamav = new Clamav();
    private Storage storage = new Storage();
    private Cli cli = new Cli();

    public Security getSecurity() { return security; }
    public void setSecurity(Security security) { this.security = security; }

    public Grid getGrid() { return grid; }
    public void setGrid(Grid grid) { this.grid = grid; }

    public Bao getBao() { return bao; }
    public void setBao(Bao bao) { this.bao = bao; }

    public Clamav getClamav() { return clamav; }
    public void setClamav(Clamav clamav) { this.clamav = clamav; }

    public Storage getStorage() { return storage; }
    public void setStorage(Storage storage) { this.storage = storage; }

    public Cli getCli() { return cli; }
    public void setCli(Cli cli) { this.cli = cli; }

    public static class Security {
        private int maxFailedAttempts = 5;
        private int lockMinutes = 15;
        private int passwordMinLength = 12;

        public int getMaxFailedAttempts() { return maxFailedAttempts; }
        public void setMaxFailedAttempts(int maxFailedAttempts) { this.maxFailedAttempts = maxFailedAttempts; }
        public int getLockMinutes() { return lockMinutes; }
        public void setLockMinutes(int lockMinutes) { this.lockMinutes = lockMinutes; }
        public int getPasswordMinLength() { return passwordMinLength; }
        public void setPasswordMinLength(int passwordMinLength) { this.passwordMinLength = passwordMinLength; }
    }

    public static class Grid {
        private int maxFullRows = 1000;

        public int getMaxFullRows() { return maxFullRows; }
        public void setMaxFullRows(int maxFullRows) { this.maxFullRows = maxFullRows; }
    }

    public static class Bao {
        private boolean enabled;
        private String url = "https://127.0.0.1:8200";
        private String caFile = "";
        private int timeoutMillis = 3000;
        private String encryptionRoleId = "";
        private String encryptionSecretId = "";
        private String decryptionRoleId = "";
        private String decryptionSecretId = "";
        private String rrnKey = "";
        private String accountKey = "";
        private String holderKey = "";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public String getCaFile() { return caFile; }
        public void setCaFile(String caFile) { this.caFile = caFile; }
        public int getTimeoutMillis() { return timeoutMillis; }
        public void setTimeoutMillis(int timeoutMillis) { this.timeoutMillis = timeoutMillis; }
        public String getEncryptionRoleId() { return encryptionRoleId; }
        public void setEncryptionRoleId(String encryptionRoleId) { this.encryptionRoleId = encryptionRoleId; }
        public String getEncryptionSecretId() { return encryptionSecretId; }
        public void setEncryptionSecretId(String encryptionSecretId) { this.encryptionSecretId = encryptionSecretId; }
        public String getDecryptionRoleId() { return decryptionRoleId; }
        public void setDecryptionRoleId(String decryptionRoleId) { this.decryptionRoleId = decryptionRoleId; }
        public String getDecryptionSecretId() { return decryptionSecretId; }
        public void setDecryptionSecretId(String decryptionSecretId) { this.decryptionSecretId = decryptionSecretId; }
        public String getRrnKey() { return rrnKey; }
        public void setRrnKey(String rrnKey) { this.rrnKey = rrnKey; }
        public String getAccountKey() { return accountKey; }
        public void setAccountKey(String accountKey) { this.accountKey = accountKey; }
        public String getHolderKey() { return holderKey; }
        public void setHolderKey(String holderKey) { this.holderKey = holderKey; }
    }

    public static class Clamav {
        private String host = "127.0.0.1";
        private int port = 3310;
        private int timeoutMillis = 15000;
        private long maxScanBytes = 5_242_880L;

        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public int getTimeoutMillis() { return timeoutMillis; }
        public void setTimeoutMillis(int timeoutMillis) { this.timeoutMillis = timeoutMillis; }
        public long getMaxScanBytes() { return maxScanBytes; }
        public void setMaxScanBytes(long maxScanBytes) { this.maxScanBytes = maxScanBytes; }
    }

    public static class Storage {
        private String directory = "/var/lib/eduops/files";

        public String getDirectory() { return directory; }
        public void setDirectory(String directory) { this.directory = directory; }
    }

    public static class Cli {
        private boolean migrateOnly = false;
        private boolean bootstrapSuperadmin = false;
        private String loginId = "";
        private String displayName = "";
        private String password = "";

        public boolean isMigrateOnly() { return migrateOnly; }
        public void setMigrateOnly(boolean migrateOnly) { this.migrateOnly = migrateOnly; }
        public boolean isBootstrapSuperadmin() { return bootstrapSuperadmin; }
        public void setBootstrapSuperadmin(boolean bootstrapSuperadmin) { this.bootstrapSuperadmin = bootstrapSuperadmin; }
        public String getLoginId() { return loginId; }
        public void setLoginId(String loginId) { this.loginId = loginId; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }
}
