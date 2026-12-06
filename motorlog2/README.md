# Motorlog hosting

By default Motorlog stores its database, configuration, installation guard and sessions outside the public document root. Existing XAMPP installations do not need changes.

## Shared hosting (InfinityFree)

1. Upload the application including private-storage/.htaccess using FTP. Make sure hidden files are included.
2. Leave the private-storage directory writable by PHP and test HTTP access to a harmless text file inside it. The request MUST return 403 (or 404); do not proceed if the file can be downloaded. Remove the test file.
3. Uncomment SetEnv MOTORLOG_SHARED_HOSTING 1 in the root .htaccess. Do not set MOTORLOG_DATA_DIR at the same time.
4. If this host already contains a Motorlog workspace, back up and migrate its entire private data directory before activating this mode. Never initialize a second empty workspace over existing data.
5. Open the site. For a new installation, use the MySQL database credentials provided by the host if PDO SQLite is unavailable.

Never remove the deny-all .htaccess or use shared mode on a host that ignores Apache access rules. Do not upload private-storage contents to Git. Back up this folder and your database securely.
