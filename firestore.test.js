const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_controller_123";
const BOB_UID = "bob_intruder_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validPairingPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    ownerUid: uid,
    pairingCode: "K9M4P2",
    status: "WAITING",
    targetDeviceId: "target-uuid-0001",
    targetDeviceName: "Pixel 9 Pro",
    controllerOnline: false,
    targetOnline: true,
    targetLastSeenAt: now,
    targetBatteryPct: 84,
    targetCharging: false,
    targetNetworkType: "WIFI",
    targetTorchOn: false,
    targetVolumePct: 50,
    targetRinging: false,
    targetAccessibilityEnabled: false,
    reconnectCount: 0,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write pairings, commands, or events", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("pairings").where("ownerUid", "==", ALICE_UID).get());
  await assertFails(
    unauthDb.collection("pairings").doc("pair_1").set(validPairingPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("pairings").doc("pair_1").collection("commands").doc("cmd_1").get()
  );
});

test("Owner can create WAITING pairing, claim it once (PAIRED), update telemetry/heartbeat, and unpair (terminal)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const pairingRef = aliceDb.collection("pairings").doc("pair_1");

  // 1. Target creates WAITING pairing
  await assertSucceeds(pairingRef.set(validPairingPayload(ALICE_UID)));

  // 2. Controller claims one-time code -> PAIRED & CONSUMED
  await assertSucceeds(
    pairingRef.update({
      status: "PAIRED",
      pairingCode: "CONSUMED",
      controllerDeviceId: "ctrl-uuid-0001",
      controllerDeviceName: "Pixel Fold",
      controllerOnline: true,
      controllerLastSeenAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // 3. Target pushes telemetry & increments reconnectCount
  await assertSucceeds(
    pairingRef.update({
      targetOnline: true,
      targetLastSeenAt: new Date(Date.now() - 500),
      targetBatteryPct: 82,
      targetCharging: true,
      targetNetworkType: "CELLULAR",
      targetTorchOn: true,
      targetVolumePct: 75,
      targetRinging: false,
      targetAccessibilityEnabled: true,
      reconnectCount: 2,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // 4. Reject shadow field or future timestamp or re-claiming already PAIRED pairing
  await assertFails(
    pairingRef.update({
      status: "WAITING",
      pairingCode: "NEW123",
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    pairingRef.update({
      ghostAdminFlag: true,
      targetOnline: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    pairingRef.update({
      targetOnline: true,
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // 5. Unpair transitions to terminal UNPAIRED state; subsequent updates must fail
  await assertSucceeds(
    pairingRef.update({
      status: "UNPAIRED",
      pairingCode: "CONSUMED",
      controllerOnline: false,
      targetOnline: false,
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    pairingRef.update({
      targetOnline: true,
      updatedAt: new Date(Date.now() - 50),
    })
  );
});

test("Cross-user isolation blocks Bob from reading, querying, claiming, or sending commands to Alice pairing", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(aliceDb.collection("pairings").doc("pair_alice").set(validPairingPayload(ALICE_UID)));

  await assertFails(bobDb.collection("pairings").doc("pair_alice").get());
  await assertFails(bobDb.collection("pairings").where("ownerUid", "==", ALICE_UID).get());
  await assertFails(bobDb.collection("pairings").get());
  await assertFails(
    bobDb.collection("pairings").doc("pair_alice").update({
      status: "PAIRED",
      pairingCode: "CONSUMED",
      controllerDeviceId: "bob-ctrl-1",
      controllerDeviceName: "Bob Phone",
      controllerOnline: true,
      controllerLastSeenAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("pairings").doc("pair_alice").collection("commands").doc("cmd_evil").set({
      ownerUid: ALICE_UID,
      pairingId: "pair_alice",
      senderDeviceId: "bob-ctrl-1",
      targetDeviceId: "target-uuid-0001",
      action: "TORCH_ON",
      status: "PENDING",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Commands and Events enforce PAIRED parent, valid actions, terminal ACKED locking, and filtered queries", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const pairingRef = aliceDb.collection("pairings").doc("pair_cmd_test");
  await assertSucceeds(pairingRef.set(validPairingPayload(ALICE_UID)));

  // Cannot dispatch command while pairing is still WAITING
  await assertFails(
    pairingRef.collection("commands").doc("cmd_early").set({
      ownerUid: ALICE_UID,
      pairingId: "pair_cmd_test",
      senderDeviceId: "ctrl-uuid-0001",
      targetDeviceId: "target-uuid-0001",
      action: "PING",
      status: "PENDING",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Pair first
  await assertSucceeds(
    pairingRef.update({
      status: "PAIRED",
      pairingCode: "CONSUMED",
      controllerDeviceId: "ctrl-uuid-0001",
      controllerDeviceName: "Pixel Fold",
      controllerOnline: true,
      controllerLastSeenAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Dispatch valid command
  const cmdRef = pairingRef.collection("commands").doc("cmd_1");
  await assertSucceeds(
    cmdRef.set({
      ownerUid: ALICE_UID,
      pairingId: "pair_cmd_test",
      senderDeviceId: "ctrl-uuid-0001",
      targetDeviceId: "target-uuid-0001",
      action: "TORCH_ON",
      status: "PENDING",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Filtered Kotlin query succeeds; unfiltered list fails
  await assertSucceeds(
    pairingRef.collection("commands").where("ownerUid", "==", ALICE_UID).get()
  );
  await assertFails(pairingRef.collection("commands").get());

  // Target acknowledges command (PENDING -> ACKED)
  await assertSucceeds(
    cmdRef.update({
      status: "ACKED",
      resultMessage: "Flashlight enabled",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Terminal ACKED command cannot be mutated again
  await assertFails(
    cmdRef.update({
      status: "FAILED",
      resultMessage: "Tampered",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Append-only ConnectionEvent create succeeds, update fails
  const evtRef = pairingRef.collection("events").doc("evt_1");
  await assertSucceeds(
    evtRef.set({
      ownerUid: ALICE_UID,
      pairingId: "pair_cmd_test",
      deviceId: "target-uuid-0001",
      eventType: "BOOT_RECOVERY",
      detail: "Auto-reconnected after device reboot",
      createdAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(evtRef.update({ detail: "Tampered" }));
  await assertSucceeds(
    pairingRef.collection("events").where("ownerUid", "==", ALICE_UID).get()
  );
});

test("Cloud Vault enforces user ownership, schema validation, immutable createdAt, and rejects unauth or cross-user access", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const created = new Date(Date.now() - 4000);
  const validVault = {
    userId: ALICE_UID,
    encryptedEnvelope: "PLBACKUP1:eyJ2IjoxLCJrZGYiOiJQQktERjItU0hBMjU2In0=",
    deviceCount: 2,
    macroCount: 3,
    ruleCount: 4,
    updatedLabel: "2 devices • 3 macros • 4 rules",
    createdAt: created,
    updatedAt: created,
  };

  const aliceVaultRef = aliceDb.collection("users").doc(ALICE_UID).collection("vault").doc("default");
  const bobAsAliceRef = bobDb.collection("users").doc(ALICE_UID).collection("vault").doc("default");

  // Unauthenticated cannot read or write vault
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("vault").doc("default").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("vault").doc("default").set(validVault));

  // Owner create & list succeed
  await assertSucceeds(aliceVaultRef.set(validVault));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("vault").get());

  // Cross-user read/list/write denied
  await assertFails(bobAsAliceRef.get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("vault").get());
  await assertFails(
    bobAsAliceRef.set({
      ...validVault,
      userId: BOB_UID,
    })
  );

  // Partial update preserving createdAt & userId succeeds
  await assertSucceeds(
    aliceVaultRef.update({
      encryptedEnvelope: "PLBACKUP1:eyJ2IjoxLCJ1cGRhdGVkIjp0cnVlfQ==",
      deviceCount: 3,
      macroCount: 4,
      ruleCount: 5,
      updatedLabel: "3 devices • 4 macros • 5 rules",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow key, immutable createdAt mutation, future timestamp, and out-of-range counts fail
  await assertFails(
    aliceVaultRef.update({
      ghostRole: "admin",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceVaultRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceVaultRef.update({
      updatedAt: new Date(Date.now() + 60000),
    })
  );
  await assertFails(
    aliceVaultRef.update({
      deviceCount: 99,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner delete succeeds
  await assertSucceeds(aliceVaultRef.delete());
});

test("Audio Loop Clips enforce user ownership, strict schema, immutable segments, retention bounds, and auto-purge delete", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const recordedMs = Date.now() - 35_000;
  const validClip = {
    userId: ALICE_UID,
    deviceLabel: "Pixel 9 Target",
    source: "LIVE_STREAM",
    codec: "IMA_ADPCM_8K",
    sampleRateHz: 8000,
    durationSec: 30,
    byteSize: 120008,
    retentionHours: 24,
    audioBase64: "QUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFB",
    recordedAtMs: recordedMs,
    expiresAtMs: recordedMs + 24 * 3_600_000,
    createdAt: new Date(Date.now() - 1500),
  };

  const aliceClipRef = aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("clip_001");
  const bobAsAliceRef = bobDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("clip_001");

  // Unauthenticated denied
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("audioLoops").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("clip_001").set(validClip));

  // Owner empty list, create, get, and list succeed
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").get());
  await assertSucceeds(aliceClipRef.set(validClip));
  await assertSucceeds(aliceClipRef.get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").orderBy("recordedAtMs", "desc").get());

  // 7-day retention allowed
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("clip_7d").set({
      ...validClip,
      source: "MIC_LOOP",
      retentionHours: 168,
      expiresAtMs: recordedMs + 168 * 3_600_000,
      createdAt: new Date(Date.now() - 1200),
    })
  );

  // Cross-user read/list/create/delete denied
  await assertFails(bobAsAliceRef.get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("audioLoops").get());
  await assertFails(bobAsAliceRef.set({ ...validClip, userId: BOB_UID }));
  await assertFails(bobAsAliceRef.delete());

  // Updates forbidden (immutable audio loop segments)
  await assertFails(aliceClipRef.update({ deviceLabel: "Tampered" }));

  // Invalid retentionHours, expiresAtMs <= recordedAtMs, shadow key, @DocumentId `id`, future timestamp fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("bad_ret").set({
      ...validClip,
      retentionHours: 48,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("bad_exp").set({
      ...validClip,
      expiresAtMs: recordedMs - 10,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("bad_id").set({
      ...validClip,
      id: "bad_id",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audioLoops").doc("bad_future").set({
      ...validClip,
      createdAt: new Date(Date.now() + 60_000),
    })
  );

  // Owner delete succeeds (supports 24h / 7d auto-loop purge)
  await assertSucceeds(aliceClipRef.delete());
});

