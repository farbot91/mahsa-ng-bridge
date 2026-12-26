# Security guidance

## Report a security issue

Do not open a public issue containing captured configuration links, credentials, signing files, or other private data. If GitHub's private vulnerability reporting is enabled for this repository, use it for security reports. Otherwise, contact the repository owner privately before sharing details.

## Sensitive data

Captured configuration URLs may include credentials or provide access to VPN servers. Do not attach real URLs, exported configuration files, device databases, or keystores to issues or pull requests. The local PKCS#12 certificate in the app assets is for this loopback proxy only and is not a trusted public CA.
