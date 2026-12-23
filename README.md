<p align="center">
  <img src="docs/images/readme/banner.png" alt="Comics Hub: your daily comics. No ads. No paywalls. No nonsense." width="820">
</p>

<p align="center">
  <a href="https://github.com/KKDad/ComicCacher/actions/workflows/gradle.yml"><img src="https://github.com/KKDad/ComicCacher/actions/workflows/gradle.yml/badge.svg" alt="Backend CI"></a>
  <a href="https://github.com/KKDad/ComicCacher/actions/workflows/comic-hub.yml"><img src="https://github.com/KKDad/ComicCacher/actions/workflows/comic-hub.yml/badge.svg" alt="Frontend CI"></a>
  <img src="https://img.shields.io/badge/Java-25-orange" alt="Java 25">
  <img src="https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F" alt="Spring Boot 4.2">
  <img src="https://img.shields.io/badge/Next.js-16-black" alt="Next.js 16">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-yellow.svg" alt="License: MIT"></a>
</p>

ComicCacher is a self-hosted comic strip reader. It downloads your favorite strips every morning, keeps them on your own server, and serves them through Comics Hub, a reading app for desktop and phone.

<p align="center">
  <img src="docs/images/readme/dashboard.png" alt="The Comics Hub home page: continue reading, favorites and the latest strips" width="900">
</p>

## Features

- **Today:** all of your favorites for the day on one page.
- **Reader:** scroll or swipe through a comic, jump to a date, or open a strip fullscreen. Your place in each comic is saved.
- **Library:** browse and filter every comic, and pick your favorites.
- **Light and dark themes**, following your system setting by default.
- **Automatic downloads:** missed days are filled in later, and duplicate or broken images are skipped.
- **Simple to host:** two containers and a folder of files, with no database.

<table>
  <tr>
    <td width="50%"><img src="docs/images/readme/reader.png" alt="Reading one comic: strips in order, with fullscreen and favorite buttons above and a floating Previous, date and Next bar below"></td>
    <td width="50%"><img src="docs/images/readme/today.png" alt="Today: every favorite comic for the day on one page, with the Comics button and the floating date bar"></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/images/readme/library.png" alt="The library: every comic, with a filter and favorite hearts"></td>
    <td width="50%"><img src="docs/images/readme/phones.png" alt="Comics Hub on a phone: the home page, and today's favorites with the floating date bar"></td>
  </tr>
</table>

<sub>The screenshots show invented comics with placeholder art.</sub>

## Documentation

- [Build and run](docs/running.md): run it in containers or from source
- [Supported sources](docs/sources.md): GoComics, Comics Kingdom, xkcd and ten more
- [Architecture](docs/design/architecture.md): a Spring Boot API and a Next.js web app
- [All documentation](docs/README.md): API, design and storage

## The story

This project started in **2013** as a quick C#/.NET 3.0 script to grab a few comics. Since then it has been rewritten and rearchitected more than once: first in Java and Spring, then as Spring Boot 4 with a GraphQL API, and most recently with a Next.js 16 front end. After 500+ commits it has been serving up daily laughs for over a decade.
This is a personal project, running in one form or another since 2013. Bug reports, ideas and pull requests are welcome; see [CONTRIBUTING.md](CONTRIBUTING.md).

## Notice

ComicCacher is for **personal, private use only**. Don't share downloaded comics publicly without the copyright holder's permission, and please support the artists: visit their sites, buy their books, or donate.

If you hold the rights to a comic and want it excluded, [open an issue](../../issues/new) and support for it will be removed.
