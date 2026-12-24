# Vehicle range for Dashi

[Back to the main README](../README.md)

Shows Honda's distance-to-empty estimate on Dashi's cluster card. Dashi cannot read it by itself: Honda only gives
it to system apps. This folder adds a small one, the **range reader**, to the head unit.

**This is experimental.** The reader and these scripts have run on one car, a 2022 CR-V with the 7-inch `MY16ADA`
head unit, where Dashi had had the reader before. A first install on another car has not been tried.
**Do this at your own risk.**

## Requirements

- The main README's [requirements](../README.md#requirements): the rooted 2022 CR-V and ADB over Wi-Fi.
- Dashi **0.1.29 or newer from this repository's releases**, opened once. The reader will not serve a Dashi signed
  with another key.
- A computer with `adb`. On Windows, run the scripts from Git Bash or WSL.
- Park first.

## Install

1. Download this repository (**Code → Download ZIP**, or `git clone`) and open the `range` folder.
2. Run, with your head unit's address:

   ```sh
   sh install.sh <head-unit-ip>
   ```

3. On the head unit, open Dashi and turn on **Cluster → Show vehicle range**. **Range position** chooses where it
   appears.

The script may reinstall Dashi over itself so that Android gives it access. Your settings are kept.

## Uninstall

```sh
sh uninstall.sh <head-unit-ip>
```

## What it changes, and the risks

- It adds one file, `/system/app/DashiRangeBridge.apk`, and puts `/system` back to read-only afterwards.
- As a system app, the reader is granted Honda's `VEHICLE_RW` permission, which allows **reading and writing**
  vehicle data. The reader only reads the range, and only answers Dashi. The source is in [`reader/`](reader/).
- It does not change any Honda file. A Honda firmware update or factory reset may remove it.
- Writing to `/system` on a head unit always carries some risk of leaving it in need of repair.

Range is Honda's estimate. Dashi hides it when there is no valid reading. Use the factory gauges when driving.
