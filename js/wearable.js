/**
 * Weights — Live Heart Rate Connector (Garmin Venu 4s & Google Fitbit Air)
 *
 * 1) Live 1 Hz Heart Rate over Web Bluetooth (BLE Heart Rate Service 0x180D / 0x2A37)
 *    - Garmin Venu 4s: Settings -> Health & Wellness -> Wrist Heart Rate -> Broadcast Heart Rate
 *      (or Controls menu, or auto-enable under Strength Activity Settings)
 *    - Google Fitbit Air: Google Health app -> Devices -> Fitbit Air -> Share heart rate -> Always visible
 * 2) Optional Battery (0x180F) & Device Info (0x180A) reads + RR-interval HRV (RMSSD)
 * 3) Optional Google Health API v4 (health.googleapis.com/v4) for Fitbit Air daily RHR/HRV
 * 4) Built-in live workout simulator for testing without a paired device
 */

const HEART_RATE_SERVICE = 0x180d;
const HEART_RATE_MEASUREMENT = 0x2a37;
const BATTERY_SERVICE = 0x180f;
const BATTERY_LEVEL = 0x2a19;
const DEVICE_INFO_SERVICE = 0x180a;
const MODEL_NUMBER_CHAR = 0x2a24;

export const WEARABLE_PRESETS = {
  garmin_venu_4s: {
    id: 'garmin_venu_4s',
    label: 'Garmin Venu 4s',
    shortLabel: 'Venu 4s',
    connectLabel: 'Connect Venu 4s',
    disconnectHint: 'Venu 4s disconnected · Re-enable Broadcast Heart Rate on watch.',
    stepsTitle: 'Garmin Venu 4s Setup',
    steps: [
      'Watch: <strong>Settings → Health &amp; Wellness → Wrist Heart Rate → Broadcast Heart Rate</strong> → press the <strong>top-right button</strong> to start broadcasting',
      'Auto option: <strong>Strength Settings → Broadcast Heart Rate → On</strong>',
      'Chrome (Android) or Bluefy (iOS) → <strong>Connect Venu 4s</strong>',
    ],
    zonesHint: 'Match your Venu 4s (Settings → User Profile → Heart Rate & Power Zones)',
  },
  fitbit_air: {
    id: 'fitbit_air',
    label: 'Fitbit Air',
    shortLabel: 'Fitbit',
    connectLabel: 'Connect Fitbit',
    disconnectHint: 'Fitbit disconnected · Check Share heart rate → Always visible in Google Health.',
    stepsTitle: 'Fitbit Live Heart Rate Setup',
    steps: [
      '<strong>Google Health</strong> → top-left battery/device icon → <strong>Fitbit Air → Share heart rate</strong>',
      'Turn on <strong>Always visible</strong> — if already on from an earlier workout, toggle <strong>Off → On</strong> once to refresh broadcast',
      'Tap <strong>Connect Fitbit</strong> &amp; approve the <strong>Share / Pair</strong> prompt if shown',
    ],
    zonesHint: 'Karvonen HR reserve zones (Z1–Z5)',
  },
};

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function withTimeout(promise, ms, label) {
  let timerId = null;
  const timeoutPromise = new Promise((_, reject) => {
    timerId = setTimeout(() => {
      const err = new Error(`${label} timed out after ${Math.round(ms / 1000)}s`);
      err.name = 'TimeoutError';
      reject(err);
    }, ms);
  });
  return Promise.race([promise, timeoutPromise]).finally(() => {
    if (timerId !== null) clearTimeout(timerId);
  });
}

export function detectWearableType(deviceName) {
  const n = String(deviceName || '').toLowerCase();
  if (n.includes('venu') || n.includes('garmin') || n.includes('forerunner') || n.includes('fenix')) {
    return 'garmin_venu_4s';
  }
  if (
    n.includes('fitbit') ||
    n.includes('pixel') ||
    /\bair\b/.test(n) ||
    n.includes('charge') ||
    n.includes('edge') ||
    n.includes('sense') ||
    n.includes('versa') ||
    n.includes('inspire')
  ) {
    return 'fitbit_air';
  }
  return null;
}

const GOOGLE_HEALTH_BASE = 'https://health.googleapis.com/v4';
const GOOGLE_OAUTH_TOKEN_URL = 'https://oauth2.googleapis.com/token';
const PKCE_STORAGE_KEY = 'weights_gh_pkce_v1';
const BUILTIN_GOOGLE_CLIENT_ID =
  '686596967939-eoestqpnd71j460chmvigjkn15u46mm2.apps.googleusercontent.com';

export const GOOGLE_HEALTH_SCOPE_LIST = [
  'https://www.googleapis.com/auth/googlehealth.activity_and_fitness.readonly',
  'https://www.googleapis.com/auth/googlehealth.activity_and_fitness.writeonly',
  'https://www.googleapis.com/auth/googlehealth.health_metrics_and_measurements.readonly',
  'https://www.googleapis.com/auth/googlehealth.sleep.readonly',
];
export const GOOGLE_HEALTH_SCOPES = GOOGLE_HEALTH_SCOPE_LIST.join(' ');

export const GOOGLE_CLOUD_SCOPE_LIST = [
  'openid',
  'email',
  'profile',
  'https://www.googleapis.com/auth/drive.appdata',
];
export const WEARABLE_CLOUD_SCOPES = GOOGLE_CLOUD_SCOPE_LIST.join(' ');

/**
 * Parse standard Bluetooth SIG Heart Rate Measurement (0x2A37) payload.
 */
export function parseHeartRateMeasurement(rawVal) {
  const dataView =
    rawVal instanceof DataView
      ? rawVal
      : rawVal?.buffer
      ? new DataView(rawVal.buffer, rawVal.byteOffset || 0, rawVal.byteLength)
      : null;
  if (!dataView || dataView.byteLength < 2) return null;
  const flags = dataView.getUint8(0);
  const is16Bit = Boolean(flags & 0x01);
  const contactSupported = Boolean(flags & 0x04);
  const contactDetected = Boolean(flags & 0x02);
  const energyPresent = Boolean(flags & 0x08);
  const rrPresent = Boolean(flags & 0x10);

  let offset = 1;
  if (dataView.byteLength < offset + (is16Bit ? 2 : 1)) return null;
  const bpm = is16Bit ? dataView.getUint16(offset, true) : dataView.getUint8(offset);
  offset += is16Bit ? 2 : 1;

  let energyExpended = null;
  if (energyPresent && dataView.byteLength >= offset + 2) {
    energyExpended = dataView.getUint16(offset, true);
    offset += 2;
  }

  const rrIntervalsMs = [];
  if (rrPresent) {
    while (dataView.byteLength >= offset + 2) {
      const raw = dataView.getUint16(offset, true);
      // 1/1024 second units -> ms
      rrIntervalsMs.push(Math.round((raw / 1024) * 1000));
      offset += 2;
    }
  }

  return {
    bpm,
    contact: contactSupported ? contactDetected : true,
    energyExpended,
    rrIntervalsMs,
  };
}

/**
 * Compute Heart Rate Reserve (Karvonen) zone 1-5 + continuous decimal zone.
 */
export function computeHrZone(bpm, restingHr = 60, maxHr = 188) {
  const b = Number(bpm) || 0;
  const rhr = Math.max(35, Math.min(110, Number(restingHr) || 60));
  const mhr = Math.max(rhr + 40, Number(maxHr) || 188);
  if (b <= 0) {
    return { zone: 0, decimal: 0, label: 'Idle', pct: 0, color: 'var(--text-muted)' };
  }

  const hrr = Math.max(0, Math.min(1.15, (b - rhr) / (mhr - rhr)));
  const pct = Math.round(hrr * 100);

  if (hrr < 0.52) {
    return { zone: 1, decimal: +(1 + (hrr / 0.52) * 0.9).toFixed(1), label: 'Easy / Warm-up', pct, color: 'var(--success)' };
  }
  if (hrr <= 0.7) {
    return { zone: 2, decimal: +(2 + ((hrr - 0.52) / 0.18) * 0.9).toFixed(1), label: 'Zone 2 Steady', pct, color: 'hsl(188, 72%, 48%)' };
  }
  if (hrr < 0.82) {
    return { zone: 3, decimal: +(3 + ((hrr - 0.7) / 0.12) * 0.9).toFixed(1), label: 'Moderate', pct, color: 'var(--warning)' };
  }
  if (hrr < 0.92) {
    return { zone: 4, decimal: +(4 + ((hrr - 0.82) / 0.1) * 0.9).toFixed(1), label: 'Hard / VO₂', pct, color: 'var(--accent)' };
  }
  return { zone: 5, decimal: Math.min(5.9, +(5 + ((hrr - 0.92) / 0.12) * 0.9).toFixed(1)), label: 'Max Effort', pct, color: 'var(--danger)' };
}

export class WearableManager {
  constructor(getProfile, onUpdate) {
    this.getProfile = getProfile;
    this.onUpdate = onUpdate;

    this.device = null;
    this.characteristic = null;
    this.simTimerId = null;
    this.connectAttemptId = 0;
    this.userDisconnected = false;
    this.reconnectingInBg = false;
    this.hasConnectedOnce = false;
    this._receivedPacketOnStream = false;
    this._silentStreamTimer = null;
    this._boundDisconnected = null;
    this._boundHrChanged = null;
    this._firstPacketResolver = null;

    this.live = {
      status: 'disconnected', // 'disconnected' | 'connecting' | 'connected' | 'simulating' | 'error'
      connectingStage: '',
      deviceName: '',
      detectedType: null,
      bpm: null,
      batteryPct: null,
      hrvMs: null,
      contact: true,
      samples: [], // last 90 readings: { t, bpm }
      rrBuffer: [], // last 30 RR intervals (ms)
      sessionSum: 0,
      sessionCount: 0,
      sessionPeak: 0,
      estKcal: 0,
      lastSampleAt: null,
      errorMessage: '',
    };
  }

  static isBleSupported() {
    return typeof navigator !== 'undefined' && Boolean(navigator.bluetooth);
  }

  getPreset() {
    const profile = this.getProfile();
    return WEARABLE_PRESETS[profile?.deviceType] || WEARABLE_PRESETS.garmin_venu_4s;
  }

  getSnapshot() {
    const profile = this.getProfile();
    const zone = computeHrZone(this.live.bpm, profile.restingHr, profile.maxHr);
    const avgBpm =
      this.live.sessionCount > 0
        ? Math.round(this.live.sessionSum / this.live.sessionCount)
        : null;

    return {
      ...this.live,
      bleSupported: WearableManager.isBleSupported(),
      canReconnect:
        Boolean(this.device) &&
        this.hasConnectedOnce &&
        this.live.status !== 'connected' &&
        this.live.status !== 'connecting' &&
        this.live.status !== 'simulating',
      preset: this.getPreset(),
      zone,
      avgBpm,
      peakBpm: this.live.sessionPeak || null,
      restingHr: profile.restingHr,
      maxHr: profile.maxHr,
    };
  }

  resetSessionMetrics() {
    this.live.sessionSum = 0;
    this.live.sessionCount = 0;
    this.live.sessionPeak = 0;
    this.live.estKcal = 0;
    this.live.samples = [];
    this.live.rrBuffer = [];
    this.live.hrvMs = null;
    this.emit();
  }

  recordSample(bpm, contact = true, rrIntervalsMs = []) {
    const now = Date.now();
    const prevAt = this.live.lastSampleAt;
    if (this.live.status === 'connecting') {
      this.live.status = 'connected';
      this.live.connectingStage = '';
      this.live.errorMessage = '';
    }
    this.live.bpm = bpm;
    this.live.contact = contact;
    this.live.lastSampleAt = now;

    if (Array.isArray(rrIntervalsMs) && rrIntervalsMs.length) {
      for (const rr of rrIntervalsMs) {
        if (rr >= 300 && rr <= 2000) this.live.rrBuffer.push(rr);
      }
      if (this.live.rrBuffer.length > 30) {
        this.live.rrBuffer = this.live.rrBuffer.slice(-30);
      }
      if (this.live.rrBuffer.length >= 6) {
        let sumSq = 0;
        let n = 0;
        for (let i = 1; i < this.live.rrBuffer.length; i++) {
          const d = this.live.rrBuffer[i] - this.live.rrBuffer[i - 1];
          sumSq += d * d;
          n += 1;
        }
        if (n > 0) this.live.hrvMs = Math.round(Math.sqrt(sumSq / n));
      }
    }

    if (bpm > 30 && bpm < 230) {
      this.live.samples.push({ t: now, bpm });
      if (this.live.samples.length > 90) {
        this.live.samples = this.live.samples.slice(-90);
      }
      this.live.sessionSum += bpm;
      this.live.sessionCount += 1;
      if (bpm > this.live.sessionPeak) this.live.sessionPeak = bpm;

      // Body-mass-scaled active calorie estimate between samples (ACSM / Keytel HRR scaling)
      if (prevAt) {
        const dtMin = Math.min(0.25, Math.max(0, (now - prevAt) / 60000));
        const profile = this.getProfile();
        const rhr = profile.restingHr || 60;
        const bwScale = Math.max(40, Math.min(150, Number(profile.bodyweightKg) || 70)) / 70;
        const intensity = Math.max(0, (bpm - rhr) / Math.max(40, (profile.maxHr || 188) - rhr));
        const kcalPerMin = (1.35 + intensity * 10.4) * bwScale;
        this.live.estKcal += kcalPerMin * dtMin;
      }
    }

    this.emit();
  }

  _cleanupCharacteristicListener() {
    if (this.characteristic && this._boundHrChanged) {
      try {
        this.characteristic.removeEventListener('characteristicvaluechanged', this._boundHrChanged);
      } catch {
        // Ignore
      }
    }
    this.characteristic = null;
    this._boundHrChanged = null;
  }

  _forceDisconnectGatt(device) {
    if (this._silentStreamTimer) {
      clearTimeout(this._silentStreamTimer);
      this._silentStreamTimer = null;
    }
    this._cleanupCharacteristicListener();
    if (device?.gatt) {
      try {
        // Always call disconnect() even when device.gatt.connected is false:
        // on Android Chromium, this cancels any pending native connectGatt() socket!
        device.gatt.disconnect();
      } catch {
        // Ignore
      }
    }
  }

  _armSilentStreamWatchdog(device, hrChar, attemptToken) {
    if (this._silentStreamTimer) {
      clearTimeout(this._silentStreamTimer);
    }
    this._silentStreamTimer = setTimeout(() => {
      this._silentStreamTimer = null;
      if (
        this.userDisconnected ||
        attemptToken !== this.connectAttemptId ||
        this.device !== device ||
        this.live.status !== 'connected' ||
        this._receivedPacketOnStream ||
        !device?.gatt?.connected
      ) {
        return;
      }
      // If CCCD write resolved before Fitbit finished activating its HR share stream,
      // silently re-trigger startNotifications() once to kick 1 Hz packets into motion.
      hrChar.startNotifications().catch(() => {});
    }, 6000);
  }

  _attachDisconnectHandler(device) {
    if (!device) return;
    if (this._boundDisconnected) {
      try {
        device.removeEventListener('gattserverdisconnected', this._boundDisconnected);
      } catch {
        // Ignore
      }
    }
    this._boundDisconnected = () => {
      if (this.userDisconnected || this.device !== device) return;
      // Ignore transient disconnects while connectBle's own retry loop is actively running
      if (this.live.status === 'connecting') return;

      if (this.live.status === 'connected' && !this.reconnectingInBg) {
        void this._tryAutoReconnect(device);
      }
    };
    device.addEventListener('gattserverdisconnected', this._boundDisconnected);
  }

  async _tryAutoReconnect(device) {
    this.reconnectingInBg = true;
    const token = this.connectAttemptId;
    try {
      await sleep(900);
      if (this.userDisconnected || token !== this.connectAttemptId || this.device !== device) return;
      const ok = await this._establishHrStream(device, token, {
        maxTries: 2,
        silentStage: true,
        connectTimeoutMs: 6500,
      });
      if (ok) return;
    } catch {
      // Fall through to disconnected state
    } finally {
      this.reconnectingInBg = false;
    }

    if (!this.userDisconnected && this.device === device) {
      this._forceDisconnectGatt(device);
      const activePreset = WEARABLE_PRESETS[this.live.detectedType] || this.getPreset();
      this.live.status = 'disconnected';
      this.live.connectingStage = '';
      this.live.bpm = null;
      this.live.hrvMs = null;
      this.live.errorMessage = activePreset.disconnectHint;
      this.emit();
    }
  }

  async _establishHrStream(
    device,
    attemptToken,
    { maxTries = 3, silentStage = false, connectTimeoutMs = 7500 } = {}
  ) {
    let lastErr = null;

    for (let tries = 1; tries <= maxTries; tries += 1) {
      if (this.userDisconnected || attemptToken !== this.connectAttemptId) return false;

      if (!silentStage) {
        this.live.connectingStage =
          tries === 1
            ? `Connecting to ${this.live.deviceName || 'watch'}…`
            : `Completing HR handshake (${tries}/${maxTries})…`;
        this.emit();
      }

      const gattMs = tries === 1 ? connectTimeoutMs : Math.max(connectTimeoutMs, 8500);
      const serviceMs = Math.min(gattMs, 6000);
      const notifyMs = tries === 1 ? Math.min(connectTimeoutMs, 5500) : Math.min(gattMs, 7000);
      let stageLabel = 'GATT connect';

      try {
        const server = device.gatt.connected
          ? device.gatt
          : await withTimeout(device.gatt.connect(), gattMs, 'Bluetooth GATT connect');

        if (this.userDisconnected || attemptToken !== this.connectAttemptId) return false;

        stageLabel = '0x180D service';
        if (!silentStage) {
          this.live.connectingStage = 'Opening Heart Rate service (approve Share if prompted)…';
          this.emit();
        }
        const hrService = await withTimeout(
          server.getPrimaryService(HEART_RATE_SERVICE),
          serviceMs,
          'Heart Rate service lookup'
        );

        stageLabel = '0x2A37 characteristic';
        const hrChar = await withTimeout(
          hrService.getCharacteristic(HEART_RATE_MEASUREMENT),
          5000,
          'Heart Rate characteristic lookup'
        );

        this._cleanupCharacteristicListener();
        this.characteristic = hrChar;
        this._receivedPacketOnStream = false;

        const firstPacketPromise = new Promise((resolve) => {
          this._firstPacketResolver = resolve;
        });

        this._boundHrChanged = (event) => {
          if (this.userDisconnected) return;
          this._receivedPacketOnStream = true;
          if (this._firstPacketResolver) {
            const resolve = this._firstPacketResolver;
            this._firstPacketResolver = null;
            resolve(true);
          }
          const parsed = parseHeartRateMeasurement(event?.target?.value);
          if (parsed && parsed.bpm > 0) {
            this.recordSample(parsed.bpm, parsed.contact, parsed.rrIntervalsMs);
          } else if (this.live.status !== 'connected') {
            // Even a 0-bpm warmup packet proves 0x2A37 notifications are live
            this.live.status = 'connected';
            this.live.connectingStage = '';
            this.live.errorMessage = '';
            this.emit();
          }
        };

        hrChar.addEventListener('characteristicvaluechanged', this._boundHrChanged);

        stageLabel = 'HR notifications';
        if (!silentStage) {
          this.live.connectingStage = 'Starting live HR stream (tap Share on phone/watch if asked)…';
          this.emit();
        }

        // Race startNotifications() against the first incoming 0x2A37 packet AND a crisp 5.5s/7s window.
        // On Android + Fitbit Air, Google Health's initial "sharing heart rate" handshake often stalls
        // Attempt 1's startNotifications(), and Attempt 2 locks onto 1 Hz BPM immediately!
        await Promise.race([
          hrChar.startNotifications(),
          firstPacketPromise,
          sleep(notifyMs).then(() => {
            if (this.live.status === 'connected' || this._receivedPacketOnStream) return true;
            const tErr = new Error('Waiting for HR stream timed out');
            tErr.name = 'TimeoutError';
            throw tErr;
          }),
        ]);

        this._firstPacketResolver = null;
        if (this.userDisconnected || attemptToken !== this.connectAttemptId) return false;

        this.live.status = 'connected';
        this.live.connectingStage = '';
        this.live.errorMessage = '';
        this.emit();
        this._armSilentStreamWatchdog(device, hrChar, attemptToken);

        // Non-blocking initial read ONLY if characteristic explicitly supports Read
        if (hrChar.properties?.read) {
          hrChar
            .readValue()
            .then((val) => {
              const parsed = parseHeartRateMeasurement(val);
              if (parsed && parsed.bpm > 0 && !this.live.bpm) {
                this.recordSample(parsed.bpm, parsed.contact, parsed.rrIntervalsMs);
              }
            })
            .catch(() => {});
        }

        return true;
      } catch (err) {
        this._firstPacketResolver = null;
        if (err && typeof err === 'object' && !err.failedStage) {
          err.failedStage = stageLabel;
        }
        lastErr = err;
        // If notifications already started delivering packets during the race, treat as connected!
        if (this.live.status === 'connected' || this._receivedPacketOnStream) {
          this.live.status = 'connected';
          this.live.connectingStage = '';
          this.live.errorMessage = '';
          this.emit();
          return true;
        }
        // Always cancel any pending native Android connectGatt() socket before retrying or bailing!
        this._forceDisconnectGatt(device);
        if (this.userDisconnected || attemptToken !== this.connectAttemptId) return false;

        const isMissingHrService =
          err?.name === 'NotFoundError' ||
          /no services matching|0x180d|0000180d/i.test(String(err?.message || ''));
        if (isMissingHrService) {
          err.isMissingHrService = true;
          if (tries >= 2) break;
        }

        if (tries < maxTries) {
          await sleep(tries === 1 ? 750 : 1100);
        }
      }
    }

    throw lastErr || new Error('Could not start Heart Rate notifications.');
  }

  async _readOptionalDeviceMetadata(device, attemptToken) {
    // Delay slightly so we never contend with initial 0x2A37 subscription on Android GATT
    await sleep(1600);
    if (
      this.userDisconnected ||
      attemptToken !== this.connectAttemptId ||
      this.live.status !== 'connected' ||
      !device?.gatt?.connected
    ) {
      return;
    }

    const server = device.gatt;
    try {
      const battService = await withTimeout(server.getPrimaryService(BATTERY_SERVICE), 2500, 'Battery service');
      const battChar = await withTimeout(battService.getCharacteristic(BATTERY_LEVEL), 2500, 'Battery char');
      const battVal = await withTimeout(battChar.readValue(), 2500, 'Battery read');
      this.live.batteryPct = battVal.getUint8(0);
      this.emit();
    } catch {
      // Optional battery service not exposed
    }

    if (this.userDisconnected || attemptToken !== this.connectAttemptId || !device?.gatt?.connected) return;

    try {
      const infoService = await withTimeout(server.getPrimaryService(DEVICE_INFO_SERVICE), 2500, 'Info service');
      const modelChar = await withTimeout(infoService.getCharacteristic(MODEL_NUMBER_CHAR), 2500, 'Model char');
      const modelVal = await withTimeout(modelChar.readValue(), 2500, 'Model read');
      const modelStr = new TextDecoder().decode(modelVal).replace(/\0/g, '').trim();
      if (modelStr && (!device.name || device.name.length < 4)) {
        this.live.deviceName = modelStr;
      }
      const detected = detectWearableType(this.live.deviceName) || detectWearableType(modelStr);
      if (detected) this.live.detectedType = detected;
      this.emit();
    } catch {
      // Optional device info service not exposed
    }
  }

  async tryAutoConnectGrantedDevice() {
    // Only auto-reconnect if a watch was already verified & connected during this app session.
    // Never probe navigator.bluetooth.getDevices() blindly: Fitbit Air rotates its BLE address
    // between sessions, and an uncancelled connectGatt() to a stale MAC stalls Android's BLE stack!
    if (
      !WearableManager.isBleSupported() ||
      !this.device ||
      !this.hasConnectedOnce ||
      this.live.status === 'connected' ||
      this.live.status === 'connecting' ||
      this.live.status === 'simulating'
    ) {
      return false;
    }
    const cand = this.device;
    const attemptToken = ++this.connectAttemptId;
    this.userDisconnected = false;
    try {
      const ok = await this._establishHrStream(cand, attemptToken, {
        maxTries: 1,
        silentStage: true,
        connectTimeoutMs: 4000,
      });
      if (!ok) this._forceDisconnectGatt(cand);
      return ok;
    } catch {
      this._forceDisconnectGatt(cand);
      return false;
    }
  }

  async connectBle({ reuseDevice = false } = {}) {
    const preset = this.getPreset();
    if (!WearableManager.isBleSupported()) {
      this.live.status = 'error';
      this.live.connectingStage = '';
      this.live.errorMessage =
        'Web Bluetooth needs Chrome (Android/Desktop) or Bluefy (iOS). Try Simulate HR below.';
      this.emit();
      return false;
    }

    this.stopSimulation();
    const attemptToken = ++this.connectAttemptId;
    this.userDisconnected = false;

    const canReuseHandle = Boolean(reuseDevice && this.device && this.hasConnectedOnce);
    if (!canReuseHandle && this.device) {
      this._forceDisconnectGatt(this.device);
    }

    this.live.status = 'connecting';
    this.live.connectingStage = canReuseHandle
      ? 'Reconnecting…'
      : 'Select watch in Bluetooth prompt…';
    this.live.errorMessage = '';
    this.emit();

    let pickerCancelled = false;
    let rotatedAddressFallback = false;
    try {
      let device = canReuseHandle ? this.device : null;

      if (device) {
        try {
          const reconnected = await this._establishHrStream(device, attemptToken, {
            maxTries: 2,
            connectTimeoutMs: 5500,
          });
          if (reconnected) return true;
        } catch (reuseErr) {
          // Fitbit Air rotates its BLE random address whenever Share HR restarts:
          // clear the stale handle so the next tap scans fresh instead of looping on a dead MAC!
          this._forceDisconnectGatt(device);
          this.device = null;
          this.hasConnectedOnce = false;
          device = null;
          if (!navigator.userActivation?.isActive) {
            rotatedAddressFallback = true;
            throw reuseErr;
          }
        }
      }

      if (!device) {
        try {
          // Filter strictly by standard Bluetooth SIG Heart Rate Service (0x180D)!
          // Bare namePrefix filters ('Google' / 'Fitbit') make Chrome Android inject the OS-paired
          // Golden Gate companion connection even when 0x180D HR sharing is inactive or on a separate
          // random BLE address — selecting that companion bond causes GATT to hang on "Pairing…".
          device = await navigator.bluetooth.requestDevice({
            filters: [{ services: [HEART_RATE_SERVICE] }],
            optionalServices: [HEART_RATE_SERVICE, BATTERY_SERVICE, DEVICE_INFO_SERVICE],
          });
        } catch (pickErr) {
          if (pickErr?.name === 'NotFoundError') {
            pickerCancelled = true;
          }
          throw pickErr;
        }
      }

      if (this.userDisconnected || attemptToken !== this.connectAttemptId) return false;

      const candidateName = device.name || preset.label;
      const candidateType = detectWearableType(candidateName);
      this.live.deviceName = candidateName;
      this.live.detectedType = candidateType;

      const connected = await this._establishHrStream(device, attemptToken, {
        maxTries: 3,
        connectTimeoutMs: 7500,
      });
      if (!connected) {
        this._forceDisconnectGatt(device);
        return false;
      }

      // Only commit device handle & reconnect eligibility AFTER verified 0x180D connection!
      this.device = device;
      this.hasConnectedOnce = true;
      this._attachDisconnectHandler(device);

      // Fitbit Air only exposes 0x180D to third-party BLE clients; probing 0x180F/0x180A
      // over its Google Health multiplexed link can stall Android's GATT queue.
      const isFitbit =
        this.live.detectedType === 'fitbit_air' || this.getProfile()?.deviceType === 'fitbit_air';
      if (!isFitbit) {
        void this._readOptionalDeviceMetadata(device, attemptToken);
      }

      return true;
    } catch (err) {
      if (this.userDisconnected || attemptToken !== this.connectAttemptId) {
        return false;
      }
      if (pickerCancelled) {
        this.live.status = 'disconnected';
        this.live.connectingStage = '';
        this.live.errorMessage = '';
      } else {
        this.live.status = 'error';
        this.live.connectingStage = '';
        const isFitbit =
          this.live.detectedType === 'fitbit_air' || this.getProfile()?.deviceType === 'fitbit_air';
        const stageSuffix = err?.failedStage ? ` (${err.failedStage})` : '';
        if (rotatedAddressFallback) {
          this.live.errorMessage = isFitbit
            ? 'Fitbit refreshed its Bluetooth address — tap Connect Fitbit to scan & pair.'
            : 'Watch refreshed its Bluetooth connection — tap Connect to scan again.';
        } else if (err?.isMissingHrService) {
          this.live.errorMessage = isFitbit
            ? 'Fitbit paired, but "Share heart rate" is off — open Google Health → top-left device icon → Share heart rate → toggle Always visible Off → On.'
            : 'Watch paired, but Heart Rate broadcast is off — enable Broadcast Heart Rate on your watch first.';
        } else {
          this.live.errorMessage = isFitbit
            ? `BLE handshake timed out${stageSuffix} — in Google Health → Fitbit Air → Share heart rate, toggle "Always visible" Off → On to refresh broadcast, then tap Connect Fitbit.`
            : err?.message || `Could not connect to ${preset.label} over Bluetooth.`;
        }
      }
      this.emit();
      return false;
    }
  }

  disconnect() {
    this.userDisconnected = true;
    this.connectAttemptId += 1;
    this._firstPacketResolver = null;
    this.stopSimulation();
    this._forceDisconnectGatt(this.device);
    this.live.status = 'disconnected';
    this.live.connectingStage = '';
    this.live.bpm = null;
    this.live.batteryPct = null;
    this.live.hrvMs = null;
    this.live.rrBuffer = [];
    this.live.errorMessage = '';
    this.emit();
  }

  /**
   * Simulates realistic lifting + rest heart-rate fluctuations
   * so the user can preview live zones, sparkline, and recovery coaching anywhere.
   */
  startSimulation(isRestingFn) {
    this.disconnect();
    this.userDisconnected = false;
    const preset = this.getPreset();
    this.live.status = 'simulating';
    this.live.connectingStage = '';
    this.live.deviceName = `${preset.label} (Demo)`;
    this.live.detectedType = preset.id;
    this.live.batteryPct = 84;
    this.live.errorMessage = '';
    let currentBpm = 114;
    this.recordSample(currentBpm, true);

    this.simTimerId = setInterval(() => {
      const resting = typeof isRestingFn === 'function' ? isRestingFn() : false;
      const target = resting ? 102 : 146;
      const step = resting ? -2.2 : 2.8;
      const jitter = (Math.random() - 0.5) * 3;
      currentBpm = Math.round(
        Math.max(82, Math.min(168, currentBpm + (target > currentBpm ? Math.abs(step) : -Math.abs(step)) + jitter))
      );
      this.recordSample(currentBpm, true);
    }, 1000);
  }

  stopSimulation() {
    if (this.simTimerId) {
      clearInterval(this.simTimerId);
      this.simTimerId = null;
    }
  }

  /**
   * Parse downloaded Google Cloud OAuth client JSON (`{ web: { client_id, client_secret } }`
   * or `{ installed: { client_id, client_secret } }`) if pasted by the user.
   */
  static parseOAuthClientJson(rawInput) {
    const txt = String(rawInput || '').trim();
    if (!txt.startsWith('{')) return null;
    try {
      const obj = JSON.parse(txt);
      const inner = obj.web || obj.installed || obj;
      const clientId = String(inner.client_id || inner.clientId || '').trim();
      const clientSecret = String(inner.client_secret || inner.clientSecret || '').trim();
      if (!clientId) return null;
      return { clientId, clientSecret };
    } catch {
      return null;
    }
  }

  static _base64UrlEncode(bytes) {
    let bin = '';
    for (let i = 0; i < bytes.length; i += 1) bin += String.fromCharCode(bytes[i]);
    return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }

  static async generatePkcePair() {
    const rand = new Uint8Array(48);
    crypto.getRandomValues(rand);
    const codeVerifier = WearableManager._base64UrlEncode(rand);
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(codeVerifier));
    const codeChallenge = WearableManager._base64UrlEncode(new Uint8Array(digest));
    const stateBytes = new Uint8Array(16);
    crypto.getRandomValues(stateBytes);
    const oauthState = WearableManager._base64UrlEncode(stateBytes);
    return { codeVerifier, codeChallenge, oauthState };
  }

  static isPureHealthScope(scopeStr = '') {
    const parts = String(scopeStr || '')
      .trim()
      .split(/\s+/)
      .filter(Boolean);
    if (!parts.length) return false;
    return parts.every((s) => s.startsWith('https://www.googleapis.com/auth/googlehealth.'));
  }

  /**
   * Build and initiate isolated Google OAuth 2.0 flow:
   * - `purpose: 'health'` requests ONLY `GOOGLE_HEALTH_SCOPES` and omits `include_granted_scopes`
   *   so `health.googleapis.com/v4` NEVER rejects the token with 403 `DISALLOWED_OAUTH_SCOPES`.
   * - `purpose: 'cloud'` requests ONLY `openid email profile drive.appdata` for Google Sign-In & Drive backup.
   */
  static async startGoogleHealthOAuth({
    clientId = '',
    clientSecret = '',
    redirectUri,
    purpose = '', // 'health' | 'cloud'
    includeCloudSync = false,
    loginHint = '',
    promptMode = 'auto', // 'auto' | 'consent' | 'select_account'
    hasExistingRefreshToken = false,
  }) {
    const cid = String(clientId || BUILTIN_GOOGLE_CLIENT_ID).trim();
    const csec = String(clientSecret || '').trim();
    if (!cid) throw new Error('Missing Google OAuth Client ID');

    const resolvedPurpose = purpose === 'cloud' || (!purpose && includeCloudSync) ? 'cloud' : 'health';
    const { codeVerifier, codeChallenge, oauthState: rawState } = await WearableManager.generatePkcePair();
    const oauthState = `${resolvedPurpose === 'cloud' ? 'gc_' : 'gh_'}${rawState}`;
    const usePkceCode = Boolean(csec);
    const scopeStr = resolvedPurpose === 'cloud' ? WEARABLE_CLOUD_SCOPES : GOOGLE_HEALTH_SCOPES;

    try {
      sessionStorage.setItem(
        PKCE_STORAGE_KEY,
        JSON.stringify({
          codeVerifier,
          oauthState,
          purpose: resolvedPurpose,
          clientId: cid,
          clientSecret: csec,
          redirectUri,
          createdAt: Date.now(),
        })
      );
    } catch {
      // Ignore private-browsing storage restrictions
    }

    if (usePkceCode) {
      const params = new URLSearchParams({
        client_id: cid,
        redirect_uri: redirectUri,
        response_type: 'code',
        scope: scopeStr,
        code_challenge: codeChallenge,
        code_challenge_method: 'S256',
        access_type: 'offline',
        state: oauthState,
      });
      if (loginHint && promptMode !== 'select_account') {
        params.set('login_hint', loginHint);
      }
      if (promptMode === 'select_account') {
        params.set('prompt', 'select_account consent');
      } else if (promptMode === 'consent' || !hasExistingRefreshToken) {
        params.set('prompt', 'consent');
      }
      return `https://accounts.google.com/o/oauth2/v2/auth?${params.toString()}`;
    }

    const params = new URLSearchParams({
      client_id: cid,
      redirect_uri: redirectUri,
      response_type: 'token',
      scope: scopeStr,
      state: oauthState,
    });
    if (loginHint && promptMode !== 'select_account') {
      params.set('login_hint', loginHint);
    }
    if (promptMode === 'select_account') {
      params.set('prompt', 'select_account');
    } else if (promptMode === 'consent') {
      params.set('prompt', 'consent');
    }
    return `https://accounts.google.com/o/oauth2/v2/auth?${params.toString()}`;
  }

  static buildGoogleHealthAuthUrl(clientId, redirectUri) {
    const params = new URLSearchParams({
      client_id: clientId || BUILTIN_GOOGLE_CLIENT_ID,
      redirect_uri: redirectUri,
      response_type: 'token',
      scope: GOOGLE_HEALTH_SCOPES,
    });
    return `https://accounts.google.com/o/oauth2/v2/auth?${params.toString()}`;
  }

  static _resolveCallbackPurpose(returnedState = '', pkceSession = null, scopeStr = '') {
    const st = String(returnedState || '');
    if (st.startsWith('gh_')) return 'health';
    if (st.startsWith('gc_')) return 'cloud';
    if (pkceSession?.purpose === 'health' || pkceSession?.purpose === 'cloud') {
      return pkceSession.purpose;
    }
    if (WearableManager.isPureHealthScope(scopeStr)) return 'health';
    return 'cloud';
  }

  /**
   * Handle OAuth 2.0 callback on page boot: supports both PKCE `?code=...` exchange
   * AND implicit `#access_token=...`, tagging the returned auth with `purpose: 'health' | 'cloud'`.
   */
  static async consumeOAuthRedirect(wearableState = {}, redirectUri = '', cloudSyncState = null) {
    if (typeof window === 'undefined') return null;

    let pkceSession = null;
    try {
      const raw = sessionStorage.getItem(PKCE_STORAGE_KEY);
      if (raw) pkceSession = JSON.parse(raw);
    } catch {
      // Ignore
    }

    // 1. Check query string for PKCE `?code=...` or `?error=...`
    if (window.location.search) {
      const q = new URLSearchParams(window.location.search);
      const code = q.get('code');
      const oauthErr = q.get('error');
      const returnedState = q.get('state') || '';
      if (code || oauthErr) {
        try {
          window.history.replaceState(null, '', window.location.pathname);
          sessionStorage.removeItem(PKCE_STORAGE_KEY);
        } catch {
          // Ignore
        }
        if (oauthErr) {
          throw new Error(`Google authorization declined: ${oauthErr}`);
        }
        if (pkceSession?.oauthState && returnedState && pkceSession.oauthState !== returnedState) {
          throw new Error('Google OAuth state mismatch — please try again.');
        }

        const clientId =
          pkceSession?.clientId || wearableState.googleHealthClientId || BUILTIN_GOOGLE_CLIENT_ID;
        const clientSecret = pkceSession?.clientSecret || wearableState.googleHealthClientSecret || '';
        const redir =
          pkceSession?.redirectUri || redirectUri || window.location.origin + window.location.pathname;

        const body = new URLSearchParams({
          client_id: clientId,
          code,
          grant_type: 'authorization_code',
          redirect_uri: redir,
        });
        if (pkceSession?.codeVerifier) body.set('code_verifier', pkceSession.codeVerifier);
        if (clientSecret) body.set('client_secret', clientSecret);

        const res = await fetch(GOOGLE_OAUTH_TOKEN_URL, {
          method: 'POST',
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: body.toString(),
        });
        const tok = await res.json().catch(() => ({}));
        if (!res.ok || !tok.access_token) {
          throw new Error(tok.error_description || tok.error || `Token exchange HTTP ${res.status}`);
        }
        const purpose = WearableManager._resolveCallbackPurpose(
          returnedState,
          pkceSession,
          tok.scope || ''
        );
        const existingRefresh =
          purpose === 'cloud'
            ? cloudSyncState?.auth?.refreshToken || null
            : wearableState.googleHealthAuth?.refreshToken || null;
        return {
          purpose,
          mode: 'pkce',
          accessToken: tok.access_token,
          refreshToken: tok.refresh_token || existingRefresh,
          expiresAt: Date.now() + (Number(tok.expires_in) || 3590) * 1000,
          scope: tok.scope || (purpose === 'cloud' ? WEARABLE_CLOUD_SCOPES : GOOGLE_HEALTH_SCOPES),
          connectedAt: Date.now(),
        };
      }
    }

    // 2. Fallback: check hash for implicit `#access_token=...`
    const hashToken = WearableManager.extractAccessTokenFromHash();
    if (hashToken) {
      try {
        sessionStorage.removeItem(PKCE_STORAGE_KEY);
      } catch {
        // Ignore
      }
      const purpose = WearableManager._resolveCallbackPurpose(
        hashToken.state,
        pkceSession,
        hashToken.scope || ''
      );
      const existingRefresh =
        purpose === 'cloud'
          ? cloudSyncState?.auth?.refreshToken || null
          : wearableState.googleHealthAuth?.refreshToken || null;
      return {
        purpose,
        mode: 'implicit',
        accessToken: hashToken.accessToken,
        refreshToken: existingRefresh,
        expiresAt: hashToken.expiresAt,
        scope: hashToken.scope || (purpose === 'cloud' ? GOOGLE_CLOUD_SCOPES : GOOGLE_HEALTH_SCOPES),
        connectedAt: Date.now(),
      };
    }

    return null;
  }

  static extractAccessTokenFromHash() {
    if (typeof window === 'undefined' || !window.location.hash) return null;
    const params = new URLSearchParams(window.location.hash.slice(1));
    const token = params.get('access_token');
    if (token) {
      try {
        window.history.replaceState(null, '', window.location.pathname + window.location.search);
      } catch {
        // Ignore
      }
      return {
        accessToken: token,
        expiresAt: Date.now() + (Number(params.get('expires_in')) || 3600) * 1000,
        scope: params.get('scope') || '',
        state: params.get('state') || '',
      };
    }
    return null;
  }

  /**
   * Ensure a valid pure-Health access token (`googlehealth.*` scopes ONLY), silently refreshing via `refresh_token` when expired.
   */
  static async ensureValidGoogleHealthToken(wearableState) {
    const auth = wearableState?.googleHealthAuth;
    if (!auth) return null;

    if (auth.scope && !WearableManager.isPureHealthScope(auth.scope)) {
      return null;
    }

    if (auth.accessToken && Number(auth.expiresAt) > Date.now() + 60_000) {
      return auth.accessToken;
    }

    const clientId = wearableState?.googleHealthClientId || BUILTIN_GOOGLE_CLIENT_ID;
    if (!auth.refreshToken || !clientId) {
      return null;
    }

    const body = new URLSearchParams({
      client_id: clientId,
      grant_type: 'refresh_token',
      refresh_token: auth.refreshToken,
      scope: GOOGLE_HEALTH_SCOPES,
    });
    if (wearableState.googleHealthClientSecret) {
      body.set('client_secret', wearableState.googleHealthClientSecret);
    }

    const res = await fetch(GOOGLE_OAUTH_TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
    });
    const tok = await res.json().catch(() => ({}));
    if (!res.ok || !tok.access_token) {
      const err = new Error(tok.error_description || tok.error || `Token refresh HTTP ${res.status}`);
      err.code = tok.error || 'refresh_failed';
      throw err;
    }

    const nextScope = tok.scope || auth.scope || GOOGLE_HEALTH_SCOPES;
    if (!WearableManager.isPureHealthScope(nextScope)) {
      return null;
    }

    auth.accessToken = tok.access_token;
    auth.expiresAt = Date.now() + (Number(tok.expires_in) || 3590) * 1000;
    if (tok.refresh_token) auth.refreshToken = tok.refresh_token;
    auth.scope = nextScope;
    return auth.accessToken;
  }

  /**
   * Ensure a valid Google Cloud Sync (`openid email profile drive.appdata`) access token.
   */
  static async ensureValidCloudToken(cloudSyncState, wearableState = {}) {
    const auth = cloudSyncState?.auth;
    if (!auth) return null;

    if (auth.accessToken && Number(auth.expiresAt) > Date.now() + 60_000) {
      return auth.accessToken;
    }

    const clientId = wearableState?.googleHealthClientId || BUILTIN_GOOGLE_CLIENT_ID;
    if (!auth.refreshToken || !clientId) {
      return null;
    }

    const body = new URLSearchParams({
      client_id: clientId,
      grant_type: 'refresh_token',
      refresh_token: auth.refreshToken,
    });
    if (wearableState?.googleHealthClientSecret) {
      body.set('client_secret', wearableState.googleHealthClientSecret);
    }

    const res = await fetch(GOOGLE_OAUTH_TOKEN_URL, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: body.toString(),
    });
    const tok = await res.json().catch(() => ({}));
    if (!res.ok || !tok.access_token) {
      return null;
    }

    auth.accessToken = tok.access_token;
    auth.expiresAt = Date.now() + (Number(tok.expires_in) || 3590) * 1000;
    if (tok.refresh_token) auth.refreshToken = tok.refresh_token;
    if (tok.scope) auth.scope = tok.scope;
    return auth.accessToken;
  }

  static _computeMedian(values) {
    const nums = values.filter((v) => Number.isFinite(v) && v > 0).sort((a, b) => a - b);
    if (!nums.length) return null;
    const mid = Math.floor(nums.length / 2);
    return nums.length % 2 === 1 ? nums[mid] : (nums[mid - 1] + nums[mid]) / 2;
  }

  static _computeStdDev(values) {
    const nums = values.filter((v) => Number.isFinite(v) && v > 0);
    if (nums.length < 3) return null;
    const mean = nums.reduce((a, b) => a + b, 0) / nums.length;
    const variance = nums.reduce((acc, x) => acc + (x - mean) * (x - mean), 0) / nums.length;
    return Math.sqrt(variance);
  }

  static _parseProtoDurationSec(val) {
    if (typeof val === 'number') return val;
    const m = String(val || '').match(/^(-?\d+(?:\.\d+)?)s$/);
    return m ? Number(m[1]) : 0;
  }

  static _formatUtcOffsetDuration(dateObj) {
    // JS getTimezoneOffset() is minutes WEST of UTC -> invert sign for UTC offset in seconds
    const offsetSec = -dateObj.getTimezoneOffset() * 60;
    return `${offsetSec}s`;
  }

  static _parsePointTimestampMs(dp) {
    const raw =
      dp?.sleep?.interval?.endTime ||
      dp?.exercise?.interval?.startTime ||
      dp?.dailyRestingHeartRate?.date ||
      dp?.dailyHeartRateVariability?.date ||
      dp?.dailyVo2Max?.date ||
      dp?.vo2Max?.sampleTime?.physicalTime ||
      dp?.heartRate?.sampleTime?.physicalTime ||
      dp?.interval?.endTime ||
      dp?.interval?.startTime ||
      dp?.sampleTime?.physicalTime ||
      dp?.date ||
      null;
    if (!raw) return 0;
    if (typeof raw === 'object' && raw.year) {
      return Date.UTC(raw.year, (raw.month || 1) - 1, raw.day || 1, 12, 0, 0);
    }
    const ms = Date.parse(String(raw));
    return Number.isFinite(ms) ? ms : 0;
  }

  /**
   * Consolidate multi-segment / interrupted sleep periods from the same night into unified sleep nights:
   * - Deduplicates overlapping duplicate-source records (>=50% overlap, preferring stage-rich records).
   * - Merges consecutive sleep segments separated by <=5h of wakefulness (within a <=16h wall-clock span)
   *   so interrupted nights (e.g. 23:00–03:00 + 04:15–07:30) sum total asleep minutes & Deep/REM/Light stages
   *   and include the awake gap in whole-night sleep efficiency.
   * - Keeps standalone daytime catnaps (`<110m` or single explicit nap) separate so naps don't overwrite last night.
   */
  static _consolidateSleepNights(dataPoints = [], now = Date.now()) {
    if (!Array.isArray(dataPoints) || !dataPoints.length) return [];
    const cutoff14d = now - 14 * 86400000;

    const rawSegs = dataPoints
      .map((dp) => {
        const sl = dp?.sleep || dp?.value || dp || {};
        const iv = sl.interval || dp?.interval || {};
        let startMs = iv.startTime ? Date.parse(iv.startTime) : 0;
        let endMs = iv.endTime ? Date.parse(iv.endTime) : 0;
        const periodMin =
          Number(sl.summary?.minutesInSleepPeriod) ||
          (startMs && endMs && endMs > startMs ? Math.round((endMs - startMs) / 60000) : 0);

        const stageTotals = { DEEP: 0, REM: 0, LIGHT: 0, AWAKE: 0, ASLEEP: 0 };
        if (Array.isArray(sl.stages) && sl.stages.length) {
          for (const stg of sl.stages) {
            const t1 = stg.startTime ? Date.parse(stg.startTime) : 0;
            const t2 = stg.endTime ? Date.parse(stg.endTime) : 0;
            const durMin = t1 && t2 && t2 > t1 ? (t2 - t1) / 60000 : Number(stg.minutes) || 0;
            const kind = String(stg.type || '').toUpperCase();
            if (stageTotals[kind] !== undefined) stageTotals[kind] += durMin;
          }
        } else if (Array.isArray(sl.summary?.stagesSummary)) {
          const seen = new Set();
          for (const row of sl.summary.stagesSummary) {
            const kind = String(row.type || row.stage || '').toUpperCase();
            if (!kind || seen.has(kind)) continue;
            seen.add(kind);
            if (stageTotals[kind] !== undefined) {
              stageTotals[kind] += Number(row.minutes || row.durationMinutes) || 0;
            }
          }
        }

        const stagedSleepMin =
          stageTotals.DEEP + stageTotals.REM + stageTotals.LIGHT + stageTotals.ASLEEP;
        const minutesAsleep = Math.round(
          Number(sl.summary?.minutesAsleep) ||
            stagedSleepMin ||
            Math.max(0, periodMin - Math.round(stageTotals.AWAKE))
        );
        const minutesAwake = Math.round(
          Number(sl.summary?.minutesAwake) || stageTotals.AWAKE || 0
        );
        const totalPeriod = Math.max(minutesAsleep + minutesAwake, periodMin);

        if (!endMs && startMs) endMs = startMs + totalPeriod * 60000;
        if (!startMs && endMs) startMs = endMs - totalPeriod * 60000;
        if (!endMs) {
          endMs = now;
          startMs = now - totalPeriod * 60000;
        }

        return {
          startMs,
          endMs,
          minutesAsleep,
          minutesAwake,
          totalPeriod,
          deepMin: stageTotals.DEEP,
          remMin: stageTotals.REM,
          lightMin: stageTotals.LIGHT,
          hasStages: stageTotals.DEEP + stageTotals.REM + stageTotals.LIGHT > 0,
          explicitNap: Boolean(sl.metadata?.nap || sl.nap),
        };
      })
      .filter((s) => s.minutesAsleep > 0 && s.endMs >= cutoff14d)
      .sort((a, b) => a.startMs - b.startMs || b.minutesAsleep - a.minutesAsleep);

    if (!rawSegs.length) return [];

    // 1. Deduplicate overlapping duplicate-source segments (>=50% overlap of shorter segment)
    const uniqueSegs = [];
    for (const seg of rawSegs) {
      if (!uniqueSegs.length) {
        uniqueSegs.push(seg);
        continue;
      }
      const prev = uniqueSegs[uniqueSegs.length - 1];
      const overlapMs = Math.min(prev.endMs, seg.endMs) - Math.max(prev.startMs, seg.startMs);
      const minDurMs = Math.max(
        60000,
        Math.min(prev.endMs - prev.startMs, seg.endMs - seg.startMs)
      );
      if (overlapMs >= 0.5 * minDurMs) {
        if (
          (seg.hasStages && !prev.hasStages) ||
          (seg.hasStages === prev.hasStages && seg.minutesAsleep > prev.minutesAsleep)
        ) {
          uniqueSegs[uniqueSegs.length - 1] = seg;
        }
      } else {
        uniqueSegs.push(seg);
      }
    }

    // 2. Group interrupted same-night segments (gap <= 5h, total wall span <= 16h)
    const clusters = [];
    for (const seg of uniqueSegs) {
      if (!clusters.length) {
        clusters.push([seg]);
        continue;
      }
      const cur = clusters[clusters.length - 1];
      const firstStart = cur[0].startMs;
      const lastEnd = cur[cur.length - 1].endMs;
      const gapMs = Math.max(0, seg.startMs - lastEnd);
      const combinedSpanMs = seg.endMs - firstStart;
      if (gapMs <= 5 * 3600000 && combinedSpanMs <= 16 * 3600000) {
        cur.push(seg);
      } else {
        clusters.push([seg]);
      }
    }

    // 3. Build consolidated night summaries sorted newest-first
    return clusters
      .map((cluster) => {
        const startMs = cluster[0].startMs;
        const endMs = cluster[cluster.length - 1].endMs;
        const minutesAsleep = Math.round(
          cluster.reduce((acc, s) => acc + s.minutesAsleep, 0)
        );
        const internalAwake = cluster.reduce((acc, s) => acc + s.minutesAwake, 0);
        let gapAwakeMin = 0;
        for (let i = 1; i < cluster.length; i += 1) {
          gapAwakeMin += Math.max(0, (cluster[i].startMs - cluster[i - 1].endMs) / 60000);
        }
        const minutesAwake = Math.round(internalAwake + gapAwakeMin);
        const wallPeriodMin = Math.max(0, Math.round((endMs - startMs) / 60000));
        const totalPeriod = Math.max(minutesAsleep + minutesAwake, wallPeriodMin);
        const efficiencyPct =
          totalPeriod > 0 ? Math.min(100, Math.round((minutesAsleep / totalPeriod) * 100)) : null;
        const allExplicitNap = cluster.every((s) => s.explicitNap);
        const isNap = minutesAsleep < 110 || (cluster.length === 1 && allExplicitNap);

        return {
          startMs,
          endMs,
          segmentCount: cluster.length,
          isNap,
          minutesAsleep,
          minutesAwake,
          hours: Math.round((minutesAsleep / 60) * 10) / 10,
          deepMin: Math.round(cluster.reduce((acc, s) => acc + s.deepMin, 0)),
          remMin: Math.round(cluster.reduce((acc, s) => acc + s.remMin, 0)),
          lightMin: Math.round(cluster.reduce((acc, s) => acc + s.lightMin, 0)),
          efficiencyPct,
        };
      })
      .sort((a, b) => b.endMs - a.endMs);
  }

  static _extractMainSleepWindows(dataPoints = [], now = Date.now(), maxNights = 7) {
    const nights = WearableManager._consolidateSleepNights(dataPoints, now).filter(
      (n) => n.startMs > 0 && n.endMs > n.startMs + 90 * 60000
    );
    if (!nights.length) return [];
    const mainOnly = nights.filter((n) => !n.isNap);
    const source = mainOnly.length ? mainOnly : nights;
    return source.slice(0, maxNights).map((n) => ({
      startMs: n.startMs,
      endMs: n.endMs,
      durMin: n.minutesAsleep,
      isNap: n.isNap,
    }));
  }

  static _extractLowestWindowHr(rollPayload) {
    const list = rollPayload?.rollupDataPoints || rollPayload?.dataPoints || [];
    if (!Array.isArray(list) || !list.length) return null;
    const candidates = [];
    for (const r of list) {
      const hr = r?.heartRate || r?.value?.heartRate || r?.value || {};
      const avg = Number(
        hr.beatsPerMinuteAvg ??
          hr.averageBeatsPerMinute ??
          hr.beatsPerMinute ??
          hr.beatsPerMinuteMin ??
          0
      );
      if (Number.isFinite(avg) && avg >= 35 && avg <= 110) {
        candidates.push(avg);
      }
    }
    if (!candidates.length) return null;
    return Math.round(Math.min(...candidates));
  }

  static _parseSleepSummary(dataPoints = [], now = Date.now()) {
    const nights = WearableManager._consolidateSleepNights(dataPoints, now);
    if (!nights.length) return null;
    const mainSleeps = nights.filter((s) => !s.isNap);
    const latest = mainSleeps[0] || nights[0];
    const recent7d = (mainSleeps.length ? mainSleeps : nights).filter(
      (s) => s.endMs >= now - 7.5 * 86400000
    );
    const avgHours7d = recent7d.length
      ? Math.round((recent7d.reduce((acc, x) => acc + x.hours, 0) / recent7d.length) * 10) / 10
      : latest.hours;

    return {
      lastNightHours: latest.hours,
      minutesAsleep: latest.minutesAsleep,
      minutesAwake: latest.minutesAwake,
      deepMin: latest.deepMin,
      remMin: latest.remMin,
      lightMin: latest.lightMin,
      efficiencyPct: latest.efficiencyPct,
      segmentCount: latest.segmentCount,
      avgHours7d,
      recordedAt: latest.endMs,
    };
  }

  static _parseRecentExercises(dataPoints = [], localHistory = [], uploadedMap = {}, now = Date.now()) {
    if (!Array.isArray(dataPoints) || !dataPoints.length) {
      return {
        recentWorkouts: [],
        lastClimbingAt: null,
        hoursSinceClimbing: null,
        climbingMin72h: 0,
        cardioMin72h: 0,
      };
    }

    const cutoff72h = now - 72 * 3600000;
    const uploadedNames = new Set(Object.values(uploadedMap || {}).filter((v) => typeof v === 'string'));
    const recentWorkouts = [];
    let lastClimbingAt = null;
    let climbingMin72h = 0;
    let cardioMin72h = 0;

    for (const dp of dataPoints) {
      const ex = dp?.exercise || dp?.value || dp || {};
      const iv = ex.interval || dp?.interval || {};
      const startMs = iv.startTime ? Date.parse(iv.startTime) : 0;
      const endMs = iv.endTime ? Date.parse(iv.endTime) : 0;
      if (!startMs || startMs < cutoff72h) continue;

      const activeSec =
        WearableManager._parseProtoDurationSec(ex.activeDuration) ||
        (endMs > startMs ? Math.round((endMs - startMs) / 1000) : 0);
      const durationMin = Math.max(1, Math.round(activeSec / 60));
      const rawType = String(ex.exerciseType || 'WORKOUT').toUpperCase();
      const displayName = String(ex.displayName || '').trim();
      const label =
        displayName ||
        rawType
          .toLowerCase()
          .replace(/_/g, ' ')
          .replace(/\b\w/g, (c) => c.toUpperCase());

      const dpName = String(dp?.name || '');
      const matchesLocal =
        (dpName && uploadedNames.has(dpName)) ||
        /^weights\s*·/i.test(displayName) ||
        (localHistory || []).some((h) => h.date && Math.abs((h.date - h.durationMin * 60000) - startMs) < 12 * 60000) ||
        (localHistory || []).some((h) => h.date && Math.abs(h.date - (endMs || startMs)) < 12 * 60000);

      const isClimbing =
        /CLIMB|BOULDER/i.test(rawType) || /climb|boulder|kletter/i.test(displayName);
      const isWalk = /\bWALK/i.test(rawType);
      const isCardio =
        /RUN|BIK|CYCL|HIKE|HIKING|ROW|STAIR|ELLIPTICAL|SWIM|AEROBIC|HIIT|CARDIO|TREADMILL/i.test(
          rawType
        );

      const metrics = ex.metricsSummary || {};
      const kcal = metrics.caloriesKcal ? Math.round(Number(metrics.caloriesKcal)) : null;
      const avgHr = metrics.averageHeartRateBeatsPerMinute
        ? Math.round(Number(metrics.averageHeartRateBeatsPerMinute))
        : null;
      const azm = metrics.activeZoneMinutes ? Math.round(Number(metrics.activeZoneMinutes)) : null;
      const isBriskAerobicWalk = isWalk && ((avgHr && avgHr >= 112) || (azm && azm >= 10));

      if (!matchesLocal) {
        if (isClimbing) {
          climbingMin72h += durationMin;
          if (!lastClimbingAt || (endMs || startMs) > lastClimbingAt) {
            lastClimbingAt = endMs || startMs;
          }
        } else if (isCardio || isBriskAerobicWalk) {
          cardioMin72h += durationMin;
        }
      }

      recentWorkouts.push({
        name: dpName,
        type: rawType,
        label,
        startMs,
        durationMin,
        kcal,
        avgHr,
        azm,
        isClimbing,
        fromWeights: Boolean(matchesLocal),
      });
    }

    recentWorkouts.sort((a, b) => b.startMs - a.startMs);
    return {
      recentWorkouts: recentWorkouts.slice(0, 6),
      lastClimbingAt,
      hoursSinceClimbing: lastClimbingAt
        ? Math.round(((now - lastClimbingAt) / 3600000) * 10) / 10
        : null,
      climbingMin72h,
      cardioMin72h,
    };
  }

  static _parseGoogleHealthError(status, errJson, fallbackLabel = 'Google Health API') {
    const errObj = errJson?.error || {};
    const rawMsg = String(errObj.message || '').trim();
    const details = Array.isArray(errObj.details) ? errObj.details : [];
    const errors = Array.isArray(errObj.errors) ? errObj.errors : [];
    const reasons = [
      ...details.map((d) => d?.reason || ''),
      ...errors.map((e) => e?.reason || ''),
      String(errObj.status || ''),
    ]
      .filter(Boolean)
      .join(' ');
    const combined = `${reasons} ${rawMsg}`;

    let reasonCode = '';
    let friendly = '';
    const detailMetaUri = details
      .map((d) => d?.metadata?.redirect_uri || d?.metadata?.signup_url || '')
      .find(Boolean);

    if (/DISALLOWED_OAUTH_SCOPES|disallowed oauth scope|non-google health scope/i.test(combined)) {
      reasonCode = 'DISALLOWED_OAUTH_SCOPES';
      friendly = 'Health token had mixed scopes — reconnecting clean Health token…';
    } else if (/MISSING_OAUTH_SCOPE|insufficient authentication scopes|ACCESS_TOKEN_SCOPE_INSUFFICIENT/i.test(combined)) {
      reasonCode = 'MISSING_OAUTH_SCOPE';
      friendly = 'Missing Health permission — tap Permissions to check all Google Health boxes';
    } else if (/ACCOUNT_NOT_LINKED|ubermint|gaiamint|not linked to google health/i.test(combined)) {
      reasonCode = 'ACCOUNT_NOT_LINKED';
      friendly = 'Google account has no Google Health profile yet — activate profile or switch account';
    } else if (/API_PRIVATE_PREVIEW_ACCESS_DENIED|accessNotConfigured|has not been used in project/i.test(combined)) {
      reasonCode = 'API_NOT_ENABLED_OR_TESTER';
      friendly = rawMsg || 'Enable Google Health API & add this email to OAuth Test Users';
    } else if (status === 401) {
      reasonCode = 'UNAUTHENTICATED';
      friendly = 'Google Health token expired — tap Sync Now to refresh';
    } else {
      friendly = rawMsg ? `${fallbackLabel} ${status}: ${rawMsg.slice(0, 120)}` : `${fallbackLabel} ${status}`;
    }

    const err = new Error(friendly);
    err.status = status;
    err.reason = reasonCode;
    err.rawMessage = rawMsg;
    err.signupUrl = detailMetaUri || 'https://fitbit.google.com/auth/signup';
    return err;
  }

  /**
   * Pull comprehensive biometrics & activity from Google Health API v4 (`health.googleapis.com/v4`):
   * - Today + 28-day rolling RHR & HRV (RMSSD) baselines
   * - Last night's sleep duration, efficiency & Deep/REM/Light stages + 7-day sleep average
   * - Last 72h workouts & climbing/bouldering load (deduplicated against local Weights sessions)
   * - Today & 7-day Active Zone Minutes (`active-zone-minutes` rollUp), VO2 Max, and daily Steps
   */
  static async fetchGoogleHealthSummary(accessToken, options = {}) {
    if (!accessToken) throw new Error('Missing Google Health access token');
    const now = options.now || Date.now();
    const headers = {
      Authorization: `Bearer ${accessToken}`,
      Accept: 'application/json',
    };

    const getJson = async (pathWithQuery) => {
      const res = await fetch(`${GOOGLE_HEALTH_BASE}${pathWithQuery}`, { headers });
      if (!res.ok) {
        const errJson = await res.json().catch(() => null);
        throw WearableManager._parseGoogleHealthError(res.status, errJson, 'Google Health API');
      }
      return res.json();
    };

    const postRollUp = async (dataType, startMs, endMs, windowSec) => {
      const res = await fetch(`${GOOGLE_HEALTH_BASE}/users/me/dataTypes/${dataType}/dataPoints:rollUp`, {
        method: 'POST',
        headers: { ...headers, 'Content-Type': 'application/json' },
        body: JSON.stringify({
          range: {
            startTime: new Date(startMs).toISOString(),
            endTime: new Date(endMs).toISOString(),
          },
          windowSize: `${Math.max(60, Math.round(windowSec))}s`,
        }),
      });
      if (!res.ok) {
        const errJson = await res.json().catch(() => null);
        throw WearableManager._parseGoogleHealthError(res.status, errJson, 'Google Health rollUp');
      }
      return res.json();
    };

    const startOfToday = new Date(now);
    startOfToday.setHours(0, 0, 0, 0);
    const todayStartMs = startOfToday.getTime();
    const todayWindowSec = Math.max(300, Math.ceil((now - todayStartMs) / 1000));
    const weekStartMs = now - 7 * 86400000;

    // Note: `sleep` list endpoint strictly forbids `dataSourceFamily` (returns 400 INVALID_ARGUMENT if set).
    const [
      rhrRes,
      hrvRes,
      sleepRes,
      exRes,
      azmTodayRes,
      azmWeekRes,
      vo2Res,
      stepsRollRes,
    ] = await Promise.allSettled([
      getJson('/users/me/dataTypes/daily-resting-heart-rate/dataPoints?pageSize=28'),
      getJson('/users/me/dataTypes/daily-heart-rate-variability/dataPoints?pageSize=28'),
      getJson('/users/me/dataTypes/sleep/dataPoints?pageSize=35'),
      getJson('/users/me/dataTypes/exercise/dataPoints?pageSize=20'),
      postRollUp('active-zone-minutes', todayStartMs, now, todayWindowSec),
      postRollUp('active-zone-minutes', weekStartMs, now, 7 * 86400),
      getJson('/users/me/dataTypes/daily-vo2-max/dataPoints?pageSize=5').catch(() =>
        getJson('/users/me/dataTypes/vo2-max/dataPoints?pageSize=5')
      ),
      postRollUp('steps', todayStartMs, now, todayWindowSec).catch(() =>
        getJson('/users/me/dataTypes/steps/dataPoints?pageSize=30')
      ),
    ]);

    const allRejected = [rhrRes, hrvRes, sleepRes, exRes, azmTodayRes, vo2Res, stepsRollRes].every(
      (r) => r.status === 'rejected'
    );
    if (allRejected) {
      throw rhrRes.reason || sleepRes.reason || new Error('Failed to reach Google Health API v4');
    }

    const summary = {
      syncedAt: now,
      restingHr: null,
      baselineRhr28d: null,
      rhrDaysCount: 0,
      rhrSource: null,
      hrvMs: null,
      baselineHrv28d: null,
      baselineHrvSd: null,
      hrvDaysCount: 0,
      sleep: null,
      vo2Max: null,
      todayAzm: null,
      weeklyAzm: null,
      recentSteps: null,
      recentWorkouts: [],
      lastClimbingAt: null,
      hoursSinceClimbing: null,
      climbingMin72h: 0,
      cardioMin72h: 0,
    };

    // 1. Daily RHR + 28-day median baseline
    if (rhrRes.status === 'fulfilled' && Array.isArray(rhrRes.value?.dataPoints)) {
      const pts = [...rhrRes.value.dataPoints]
        .map((dp) => ({
          ts: WearableManager._parsePointTimestampMs(dp),
          v: Number(dp.dailyRestingHeartRate?.beatsPerMinute ?? dp.value?.beatsPerMinute ?? 0),
        }))
        .filter((x) => x.v >= 30 && x.v <= 130)
        .sort((a, b) => b.ts - a.ts);
      if (pts.length) {
        summary.restingHr = Math.round(pts[0].v);
        summary.rhrDaysCount = pts.length;
        summary.rhrSource = 'daily';
        const med = WearableManager._computeMedian(pts.map((x) => x.v));
        if (med) summary.baselineRhr28d = Math.round(med);
      }
    }

    // 2. Daily HRV (RMSSD) + 28-day median & personal SD (Smallest Worthwhile Change)
    if (hrvRes.status === 'fulfilled' && Array.isArray(hrvRes.value?.dataPoints)) {
      const pts = [...hrvRes.value.dataPoints]
        .map((dp) => ({
          ts: WearableManager._parsePointTimestampMs(dp),
          v: Number(
            dp.dailyHeartRateVariability?.rmssdMilliseconds ??
              dp.dailyHeartRateVariability?.deepSleepRmssdMilliseconds ??
              dp.value?.rmssdMilliseconds ??
              0
          ),
        }))
        .filter((x) => x.v >= 10 && x.v <= 240)
        .sort((a, b) => b.ts - a.ts);
      if (pts.length) {
        summary.hrvMs = Math.round(pts[0].v);
        summary.hrvDaysCount = pts.length;
        const vals = pts.map((x) => x.v);
        const med = WearableManager._computeMedian(vals);
        if (med) summary.baselineHrv28d = Math.round(med);
        const sd = WearableManager._computeStdDev(vals);
        if (sd && pts.length >= 5) summary.baselineHrvSd = Math.round(sd * 10) / 10;
      }
    }

    // 3. Sleep duration, efficiency & Deep/REM/Light stages
    if (sleepRes.status === 'fulfilled' && Array.isArray(sleepRes.value?.dataPoints)) {
      summary.sleep = WearableManager._parseSleepSummary(sleepRes.value.dataPoints, now);
    }

    // 3b. Garmin / Health Connect RHR fallback:
    // Google Health's `daily-resting-heart-rate` only computes on 1P Fitbit/Pixel streams and often
    // ignores 3P Health Connect `RestingHeartRateRecord` entries. When empty, derive Garmin-style RHR
    // (lowest 30-min average HR during sleep) from `heart-rate` rollups across synced sleep windows.
    if (!summary.restingHr) {
      const sleepPts = sleepRes.status === 'fulfilled' ? sleepRes.value?.dataPoints || [] : [];
      const sleepWindows = WearableManager._extractMainSleepWindows(sleepPts, now, 7);
      const hrWindows = sleepWindows.length
        ? sleepWindows
        : [{ startMs: now - 24 * 3600000, endMs: now }];
      const rollResults = await Promise.allSettled(
        hrWindows.map((w) => postRollUp('heart-rate', w.startMs, w.endMs, 1800))
      );
      const sleepRhrs = [];
      for (let i = 0; i < rollResults.length; i++) {
        const res = rollResults[i];
        if (res.status !== 'fulfilled') continue;
        const rhrVal = WearableManager._extractLowestWindowHr(res.value);
        if (rhrVal) sleepRhrs.push({ ts: hrWindows[i].endMs, v: rhrVal });
      }
      if (sleepRhrs.length) {
        sleepRhrs.sort((a, b) => b.ts - a.ts);
        summary.restingHr = sleepRhrs[0].v;
        summary.rhrDaysCount = sleepRhrs.length;
        summary.rhrSource = sleepWindows.length ? 'sleep_hr' : 'window_hr';
        const med = WearableManager._computeMedian(sleepRhrs.map((x) => x.v));
        if (med) summary.baselineRhr28d = Math.round(med);
      }
    }

    // 4. Recent 72h Exercises & Climbing Load
    if (exRes.status === 'fulfilled' && Array.isArray(exRes.value?.dataPoints)) {
      const parsedEx = WearableManager._parseRecentExercises(
        exRes.value.dataPoints,
        options.localHistory || [],
        options.uploadedSessionIds || {},
        now
      );
      Object.assign(summary, parsedEx);
    }

    // 5. Active Zone Minutes (Today & 7-Day Rollup)
    const sumAzmRollup = (rollPayload) => {
      const list = rollPayload?.rollupDataPoints || rollPayload?.dataPoints || [];
      if (!Array.isArray(list) || !list.length) return null;
      let total = 0;
      for (const r of list) {
        const azm = r.activeZoneMinutes || r.value?.activeZoneMinutes || {};
        total +=
          (Number(azm.sumInFatBurnHeartZone) || 0) +
          (Number(azm.sumInCardioHeartZone) || 0) +
          (Number(azm.sumInPeakHeartZone) || 0) +
          (Number(azm.activeZoneMinutes) || 0);
      }
      return Math.round(total);
    };
    if (azmTodayRes.status === 'fulfilled') {
      summary.todayAzm = sumAzmRollup(azmTodayRes.value);
    }
    if (azmWeekRes.status === 'fulfilled') {
      summary.weeklyAzm = sumAzmRollup(azmWeekRes.value);
    }

    // 6. VO2 Max
    if (vo2Res.status === 'fulfilled' && Array.isArray(vo2Res.value?.dataPoints)) {
      const pts = [...vo2Res.value.dataPoints]
        .map((dp) => ({
          ts: WearableManager._parsePointTimestampMs(dp),
          v: Number(
            dp.dailyVo2Max?.vo2Max ??
              dp.dailyVo2Max?.cardioFitnessScore ??
              dp.vo2Max?.vo2Max ??
              dp.value?.vo2Max ??
              0
          ),
        }))
        .filter((x) => x.v >= 15 && x.v <= 95)
        .sort((a, b) => b.ts - a.ts);
      if (pts[0]) summary.vo2Max = Math.round(pts[0].v * 10) / 10;
    }

    // 7. Steps (Today rollUp or raw list fallback)
    if (stepsRollRes.status === 'fulfilled') {
      const rollList = stepsRollRes.value?.rollupDataPoints;
      if (Array.isArray(rollList) && rollList.length) {
        const cnt = rollList.reduce(
          (acc, r) => acc + (Number(r.steps?.countSum ?? r.steps?.count) || 0),
          0
        );
        summary.recentSteps = Math.round(cnt);
      } else if (Array.isArray(stepsRollRes.value?.dataPoints)) {
        const cnt = stepsRollRes.value.dataPoints.reduce(
          (acc, dp) => acc + (Number(dp.steps?.count) || 0),
          0
        );
        if (cnt > 0) summary.recentSteps = Math.round(cnt);
      }
    }

    return summary;
  }

  /**
   * Apply synced Google Health summary onto `state.athlete` (today + 28d rolling baselines + SD + 7d sleep + 72h load).
   */
  static applySummaryToAthlete(athlete, summary) {
    if (!athlete || !summary) return;
    if (summary.restingHr) athlete.todayRhr = summary.restingHr;
    if (summary.hrvMs) athlete.todayHrv = summary.hrvMs;
    if (summary.baselineRhr28d && summary.rhrDaysCount >= 4) {
      athlete.baselineRhr = summary.baselineRhr28d;
    }
    if (summary.baselineHrv28d && summary.hrvDaysCount >= 4) {
      athlete.baselineHrv = summary.baselineHrv28d;
    }
    if (summary.baselineHrvSd && summary.hrvDaysCount >= 5) {
      athlete.baselineHrvSd = summary.baselineHrvSd;
    }
    if (summary.sleep?.lastNightHours) {
      athlete.sleepHours = summary.sleep.lastNightHours;
      athlete.sleepEfficiency = summary.sleep.efficiencyPct || null;
      if (summary.sleep.avgHours7d) athlete.sleepAvg7d = summary.sleep.avgHours7d;
    }
    if (summary.vo2Max) athlete.vo2Max = summary.vo2Max;
    if (summary.todayAzm !== null && summary.todayAzm !== undefined) {
      athlete.todayAzm = summary.todayAzm;
    }
    if (summary.weeklyAzm !== null && summary.weeklyAzm !== undefined) {
      athlete.weeklyAzm = summary.weeklyAzm;
    }
    athlete.climbingMin72h = Number(summary.climbingMin72h) || 0;
    athlete.cardioMin72h = Number(summary.cardioMin72h) || 0;
    if (summary.lastClimbingAt) {
      athlete.recentClimbingAt = summary.lastClimbingAt;
    } else if (
      athlete.recentClimbingAt &&
      (summary.syncedAt || Date.now()) - athlete.recentClimbingAt >= 72 * 3600000
    ) {
      athlete.recentClimbingAt = null;
    }
  }

  /**
   * Push a completed Weights workout session back into Google Health API v4
   * (`POST https://health.googleapis.com/v4/users/me/dataTypes/exercise/dataPoints`).
   */
  static async pushWorkoutToGoogleHealth(accessToken, historyEntry, options = {}) {
    if (!accessToken) throw new Error('Missing Google Health access token');
    if (!historyEntry) throw new Error('Missing workout entry');

    const endMs = Number(historyEntry.date) || Date.now();
    const durationSec = Math.max(300, Math.round((Number(historyEntry.durationMin) || 35) * 60));
    const startMs = Math.max(endMs - durationSec * 1000, Number(options.startedAt) || endMs - durationSec * 1000);

    const startDate = new Date(startMs);
    const endDate = new Date(Math.max(startMs + 60_000, endMs));
    const isRecovery = /recovery|cardio\s*&\s*core/i.test(String(historyEntry.splitName || ''));
    const exerciseType = isRecovery ? 'AEROBIC_WORKOUT' : 'STRENGTH_TRAINING';
    const bwScale = Math.max(40, Math.min(150, Number(options.bodyweightKg) || 70)) / 70;

    const estKcal =
      Number(historyEntry.estKcal) > 0
        ? Math.round(Number(historyEntry.estKcal))
        : Math.round((durationSec / 60) * (isRecovery ? 5.6 : 6.1) * bwScale);

    const metricsSummary = {
      caloriesKcal: estKcal,
    };
    if (Number(historyEntry.avgBpm) > 40) {
      metricsSummary.averageHeartRateBeatsPerMinute = Math.round(Number(historyEntry.avgBpm));
    }

    const exercisePayload = {
      interval: {
        startTime: startDate.toISOString(),
        startUtcOffset: WearableManager._formatUtcOffsetDuration(startDate),
        endTime: endDate.toISOString(),
        endUtcOffset: WearableManager._formatUtcOffsetDuration(endDate),
      },
      exerciseType,
      displayName: `Weights · ${historyEntry.splitName || 'Strength'}`,
      activeDuration: `${Math.round((endDate.getTime() - startDate.getTime()) / 1000)}s`,
      metricsSummary,
    };

    const url = `${GOOGLE_HEALTH_BASE}/users/me/dataTypes/exercise/dataPoints`;
    const sendPost = async (bodyObj) =>
      fetch(url, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${accessToken}`,
          'Content-Type': 'application/json',
          Accept: 'application/json',
        },
        body: JSON.stringify(bodyObj),
      });

    // Try with explicit ACTIVELY_MEASURED dataSource first; retry minimal `{ exercise }` if self-source rejects dataSource fields
    let res = await sendPost({
      dataSource: { recordingMethod: 'ACTIVELY_MEASURED' },
      exercise: exercisePayload,
    });
    if (res.status === 400) {
      res = await sendPost({ exercise: exercisePayload });
    }

    const data = await res.json().catch(() => ({}));
    if (!res.ok) {
      throw WearableManager._parseGoogleHealthError(res.status, data, 'Google Health write');
    }

    return {
      name: data.name || `written_${historyEntry.id}`,
      exerciseType,
      caloriesKcal: estKcal,
      syncedAt: Date.now(),
    };
  }

  emit() {
    this.onUpdate(this.getSnapshot());
  }
}
