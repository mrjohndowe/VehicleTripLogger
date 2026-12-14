# VehicleTripLogger

[![Language: PHP](https://img.shields.io/badge/language-PHP-blue?logo=php&logoColor=white&style=flat-square)](https://www.php.net/)
[![Language: Python](https://img.shields.io/badge/language-Python-yellow?logo=python&logoColor=white&style=flat-square)](https://www.python.org/)
[![Language: Kotlin](https://img.shields.io/badge/language-Kotlin-purple?logo=kotlin&logoColor=white&style=flat-square)](https://kotlinlang.org/)
[![Language: Swift](https://img.shields.io/badge/language-Swift-orange?logo=swift&logoColor=white&style=flat-square)](https://swift.org/)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-green.svg?style=flat-square)](LICENSE)

## Overview

**VehicleTripLogger** is a cross-platform monorepo for managing vehicle trips, fleet data, documents, and service records. It provides a full-stack solution with a PHP backend, a web-based user interface, desktop utilities, and mobile applications for Android and iOS. The project includes RESTful APIs for programmatic access, workflow automation, and asset management, making it suitable for organizations or individuals tracking vehicle activity and maintenance.

## Tech Stack

- **PHP** — Backend API and web application
- **Python** — Desktop utilities (e.g., reporting)
- **Kotlin** — Android mobile app
- **Swift** — iOS mobile app
- **JavaScript & CSS** — Web interface assets
- **PowerShell** — Utility scripts
- **Pillow** (Python) — Image processing for desktop tools

## Prerequisites

- **PHP** (7.4+ recommended)
- **Python** (3.8+), with `pip` for dependency management
- **Node.js & npm** (if modifying frontend assets)
- **Gradle** (for building Android app)
- **Android Studio** (for Android development)
- **Xcode** (for iOS development)
- **Web Server** (Apache or compatible, with `.htaccess` support)
- **Composer** (if using PHP dependencies)
- **Pillow** Python library:  
  ```bash
  pip install Pillow
  ```

## Installation

1. **Clone the repository**
   ```bash
   git clone https://github.com/mrjohndowe/VehicleTripLogger.git
   cd VehicleTripLogger
   ```

2. **Set up the PHP backend**
   ```bash
   cd motorlog2
   # Place this directory on your web server (e.g., Apache with mod_rewrite enabled)
   # Configure .htaccess rules as needed
   ```

3. **Install Python dependencies (for desktop tools)**
   ```bash
   cd desktop
   pip install -r requirements.txt
   ```

4. **Build the Android app**
   ```bash
   cd ../../app
   ./gradlew assembleDebug
   # Or open in Android Studio
   ```

5. **Build the iOS app**
   ```bash
   cd ../ios
   # Open VehicleTripLogger.xcodeproj in Xcode and build/run
   ```

6. **(Optional) Configure web server**
   - Ensure `.htaccess` files are in place for routing and security.

## Usage

- **Web Application:**  
  Deploy the `motorlog2` directory to your web server and access via browser.

- **API Access:**  
  Use the documented REST endpoints to manage trips, fleet, documents, and services.

- **Desktop Utilities:**  
  Run Python scripts in the `desktop` folder for reporting or batch operations.

- **Mobile App:**  
  - **Android:** Install the APK built from the `app` directory.
  - **iOS:** Build and install via Xcode from the `ios` directory.

- **Scripts:**  
  Use `mobileConnection.ps1` for PowerShell-based mobile connection utilities.

## Project Structure

```
VehicleTripLogger/
├── .github/workflows/              # CI/CD workflows (build, release)
│   ├── build-apk.yml
│   └── release-motorlog.yml
├── app/                            # Android app (Kotlin)
│   ├── build.gradle.kts
│   └── src/main/
├── ios/                            # iOS app (Swift)
│   └── VehicleTripLogger/
│       ├── Assets.xcassets/
│       ├── MotorlogAPI.swift
│       ├── PrivacyInfo.xcprivacy
│       └── VehicleTripLoggerApp.swift
├── motorlog2/                      # PHP backend (web/API)
│   ├── assets/                     # CSS, JS, icons, etc.
│   ├── catalog/                    # Datasets and provenance
│   ├── desktop/                    # Desktop tools (Python scripts)
│   ├── lib/                        # PHP modules (access, core, documents, etc.)
│   ├── index.php                   # Web entry point
│   └── ...
├── mobileConnection.ps1            # PowerShell script(s)
├── LICENSE
├── README.md
└── ...
```

## API Endpoints

| Method | Endpoint         | Description                       |
|--------|------------------|-----------------------------------|
| GET    | `/trip_routes`   | Retrieve trip routes              |
| POST   | `/trip_routes`   | Create a new trip route           |
| GET    | `/fleet`         | Retrieve fleet information        |
| POST   | `/fleet`         | Add new fleet data                |
| GET    | `/documents`     | Retrieve documents                |
| POST   | `/documents`     | Upload or create documents        |
| GET    | `/services`      | Retrieve service records          |
| POST   | `/services`      | Add new service record            |
| GET    | `/access`        | Manage access control             |
| GET    | `/printing`      | Handle printing tasks             |
| GET    | `/view`          | General view rendering            |
| GET    | `/core`          | Core application logic access     |

## Contributing

Contributions are welcome! To contribute:

1. **Fork** this repository.
2. **Create a branch** for your feature/fix.
3. **Commit** your changes.
4. **Open a Pull Request** with a clear description.

Please follow best practices and ensure your code passes any existing tests.

## License

This project is licensed under the [Apache License 2.0](LICENSE).  
You are free to use, modify, and distribute this software under the terms of the license.

---
[![README powered by ReadmeAI](https://img.shields.io/badge/README-powered%20by%20ReadmeAI-4c9be8?style=flat-square&logo=markdown)](https://www.readmeai.in)