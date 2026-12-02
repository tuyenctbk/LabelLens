const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

function validProfilePayload(uid, ts) {
  return {
    userId: uid,
    name: "Leo (Toddler)",
    roleTag: "Child",
    active: true,
    allergens: ["DAIRY", "PEANUT", "CASHEW"],
    dietaryRules: ["HALAL"],
    skincareRules: ["FRAGRANCE_FREE"],
    customKeywords: ["carrageenan"],
    severeAllergyAcknowledged: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validShelfPayload(uid, ts) {
  return {
    userId: uid,
    productName: "Tretinoin 0.025% Gel",
    brand: "DermLab",
    stepCategory: "TREATMENT",
    routineTime: "PM",
    activeKeys: ["RETINOID"],
    notes: "Use 3x per week",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validScanPayload(uid, ts) {
  return {
    userId: uid,
    productName: "Matcha Almond Biscuit",
    category: "FOOD",
    detectedLanguage: "ja",
    overallTier: "TRIGGER",
    plainEnglishSummary: "Contains hidden dairy (whey) and cashew nuts.",
    rawExtractedText: "原材料: 小麦粉、ホエイパウダー、カシューナッツ、E471",
    crossContaminationWarning: "Manufactured on equipment that processes peanuts.",
    checkedProfileNames: ["Leo (Toddler)"],
    flaggedCount: 2,
    cautionCount: 1,
    conflictWarnings: [],
    ingredients: [
      {
        raw: "ホエイパウダー",
        canonicalEn: "Whey Powder",
        riskTier: "TRIGGER",
        matchedProfiles: ["Leo (Toddler)"],
        reason: "Hidden dairy protein (milk derivative).",
        sourceEngine: "DETERMINISTIC+AI",
      },
    ],
    favorite: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("profiles").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("shelf").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("scans").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("profiles").doc("p1").set(validProfilePayload(ALICE_UID, ts))
  );
});

test("FamilyProfile: owner CRUD, partial toggle update, and security rejections", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  // Empty list query succeeds for owner
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("profiles").get());

  // Valid Kotlin-aligned create succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").set(validProfilePayload(ALICE_UID, ts))
  );

  // Partial update toggling active succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").update({
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject Shadow Update with ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_future").set(
      validProfilePayload(ALICE_UID, new Date(Date.now() + 60000))
    )
  );

  // Reject @DocumentId 'id' inside payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_id_leak").set({
      ...validProfilePayload(ALICE_UID, ts),
      id: "prof_id_leak",
    })
  );

  // Cross-user isolation: Bob cannot read, update, or delete Alice's profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("profiles").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("profiles").doc("prof_1").delete());
});

test("ShelfProduct: owner CRUD, enum validation, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("shelf").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("shelf").doc("shelf_1").set(validShelfPayload(ALICE_UID, ts))
  );

  // Partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("shelf").doc("shelf_1").update({
      routineTime: "BOTH",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid enum value rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("shelf").doc("shelf_bad").set({
      ...validShelfPayload(ALICE_UID, ts),
      routineTime: "MIDNIGHT",
    })
  );

  // Cross-user read denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("shelf").doc("shelf_1").get());
});

test("ScanRecord: owner create, favorite toggle, rename, and security bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("scans").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("scans").doc("scan_1").set(validScanPayload(ALICE_UID, ts))
  );

  // Toggle favorite succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("scans").doc("scan_1").update({
      favorite: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Rename scan succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("scans").doc("scan_1").update({
      productName: "Matcha Biscuit (Kyoto)",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Mutating immutable verdict/summary rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("scans").doc("scan_1").update({
      overallTier: "CLEAR",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid category rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("scans").doc("scan_bad").set({
      ...validScanPayload(ALICE_UID, ts),
      category: "INVALID_CAT",
    })
  );

  // Cross-user isolation
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("scans").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("scans").doc("scan_1").delete());
});

test("UsageQuotaLedger: owner create/update, grace cap bounds, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 5000);

  const validQuota = {
    userId: ALICE_UID,
    dateIso: "2026-12-02",
    visionUsed: 2,
    chatUsed: 1,
    searchUsed: 0,
    bonusGraceCredits: 0,
    graceClaimed: false,
    ecoLiteMode: false,
    fallbackCascadeCount: 0,
    createdAt: ts,
    updatedAt: ts,
  };

  // Owner create succeeds on 'daily' doc
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("daily").set(validQuota)
  );

  // Claim grace credits & enable Eco Lite succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("daily").update({
      bonusGraceCredits: 3,
      graceClaimed: true,
      ecoLiteMode: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject excessive self-granted grace credits (> 10)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("daily").update({
      bonusGraceCredits: 99,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid periodId
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("unlimited").set(validQuota)
  );

  // Cross-user read & write denied
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("daily").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("daily").update({
      visionUsed: 0,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
