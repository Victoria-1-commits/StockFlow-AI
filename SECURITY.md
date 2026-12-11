# Security

Report suspected vulnerabilities privately to the repository maintainer. Do not include JWTs, model credentials, database credentials, or real customer data in public issues.

The supplied Compose configuration binds the app to loopback. Keep Swagger and simulated payment disabled outside development. Provide independent credentials through environment variables. See [security design](docs/SECURITY.md).
