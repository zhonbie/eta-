# Third-party notices

## DSH Go pet functionality

Pet pack compatibility, the Codex Pet converter, and the pet conversion tools were adapted from [ccch1mneyyy/dsh-Go](https://github.com/ccch1mneyyy/dsh-Go) at revision `89e66cfa3ea76d04e7e6995f0e6804e3b9d70a02`.

The upstream code is licensed under the GNU Affero General Public License version 3. Its complete license text is bundled in `app/src/main/assets/licenses/DSH-Go-AGPL-3.0.txt` and in the bundled pet-theme skill. Upstream copyright and notices remain applicable. The original Eta components retain their GNU GPL version 3 license. The combined work incorporating AGPL components is distributed under the applicable combined-work terms in GPLv3 section 13 and AGPLv3 section 13. Corresponding source for this build is available in this repository, including the pet adaptation and its build files.

The affected pet format implementation is in `ui/pet/PetPackParser.kt`, `ui/pet/CodexPetPackConverter.kt` and `ui/pet/PetStore.kt`. The conversion scripts are under `app/src/main/assets/builtin_skills/pet-theme/scripts/`. The Android settings, desktop service and chat integration are adapted for Baize's Kotlin and Compose application architecture.

DSH Go's name, logos, Deepy whale, Whale girl and Pink fish artwork are excluded from the upstream source license under [ASSETS.md](https://github.com/ccch1mneyyy/dsh-Go/blob/89e66cfa3ea76d04e7e6995f0e6804e3b9d70a02/ASSETS.md). Those artwork files are not included in this adaptation. Imported packs retain their own author, source and license metadata.

## Existing White Dragon GPT artwork

The existing `app/src/main/assets/pets/bailong/` artwork comes from `hunmer/aboutme-pets`, `pets/gpt`, with base artwork credited to `lokicorvus/crosspet`. It retains the CC BY-NC-SA 4.0 attribution, noncommercial and share-alike conditions documented in `docs/design/pets.md` and the pet settings page. This adaptation does not alter or extend that artwork license.


## Baize reference artwork

The human-form Baize sprite sheets in `app/src/main/assets/pets/baize/` derive from the supplied illustration titled 《白泽》, credited in the reference to 印斯茅斯绘游人. The sprite sheets retain that credit in their manifest. The repository's source-code licenses do not grant a separate license to the illustration.
