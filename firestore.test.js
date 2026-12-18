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
const ADMIN_UID = "admin_789";
const ADMIN_EMAIL = "kb9160477@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, email = "alice@example.com") {
  const now = new Date(Date.now() - 1000);
  return {
    userId: uid,
    displayName: "Alice Studio",
    email,
    preferredLanguage: "en",
    dailyLimit: 25,
    generationsToday: 0,
    lastUsageDate: "2026-12-17",
    role: "user",
    blocked: false,
    createdAt: now,
    updatedAt: now,
  };
}

function validCreationPayload(uid) {
  const now = new Date(Date.now() - 1000);
  return {
    userId: uid,
    title: "Eid Gold Collection Poster",
    category: "POSTER",
    businessName: "Noor Boutique",
    description: "Luxury festive lawn collection",
    promptUsed: "Dark obsidian and gold poster",
    language: "bilingual",
    aspectRatio: "3:4",
    localFileName: "poster_1.png",
    textContent: "Special Offer 30% Off",
    hasMedia: true,
    createdAt: now,
    updatedAt: now,
  };
}

function validLogPayload(uid, email = "alice@example.com") {
  return {
    userId: uid,
    userEmail: email,
    featureType: "POSTER",
    modelName: "gemini-nano-banana-2.1",
    status: "SUCCESS",
    errorMessage: "",
    latencyMs: 1450,
    createdAt: new Date(Date.now() - 1000),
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

test("Unauthenticated users are denied everywhere", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("creations").get()
  );
  await assertFails(unauthDb.collection("api_logs").get());
});

test("User profile creation, update bounds, and privilege escalation prevention", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();

  // Valid create
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID))
  );

  // Self-assigned admin role on create must fail
  const escalated = validProfilePayload("eve_999");
  escalated.role = "admin";
  const eveDb = testEnv.authenticatedContext("eve_999").firestore();
  await assertFails(eveDb.collection("users").doc("eve_999").set(escalated));

  // Owner can update language and usage counter
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "ur",
      generationsToday: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Owner cannot raise their own dailyLimit or unblock themselves or inject ghost keys
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      dailyLimit: 500,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Regular user cannot list all user profiles (PII leak test)
  await assertFails(aliceDb.collection("users").get());
});

test("Creations subcollection: owner CRUD, rename, and cross-user isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceCreations = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("creations");

  // Valid create without @DocumentId id field
  await assertSucceeds(
    aliceCreations.doc("creation_1").set(validCreationPayload(ALICE_UID))
  );

  // Reject extra `id` field
  await assertFails(
    aliceCreations.doc("creation_2").set({
      id: "creation_2",
      ...validCreationPayload(ALICE_UID),
    })
  );

  // List own creations
  await assertSucceeds(aliceCreations.get());

  // Rename creation (partial update)
  await assertSucceeds(
    aliceCreations.doc("creation_1").update({
      title: "Updated Eid Poster",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot read, list, update, or delete Alice's creations
  const bobViewingAlice = bobDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("creations");
  await assertFails(bobViewingAlice.get());
  await assertFails(bobViewingAlice.doc("creation_1").get());
  await assertFails(
    bobViewingAlice.doc("creation_1").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobViewingAlice.doc("creation_1").delete());

  // Alice can delete her own creation
  await assertSucceeds(aliceCreations.doc("creation_1").delete());
});

test("API logs: scoped user query vs admin monitoring & email spoofing protection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const spoofedAdminDb = testEnv.authenticatedContext("spoof_1", {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();
  const realAdminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  await assertSucceeds(
    aliceDb.collection("api_logs").doc("log_1").set(validLogPayload(ALICE_UID))
  );

  // Filtered user query succeeds; unfiltered query fails for regular user
  await assertSucceeds(
    aliceDb.collection("api_logs").where("userId", "==", ALICE_UID).get()
  );
  await assertFails(aliceDb.collection("api_logs").get());

  // Spoofed unverified admin email cannot list all logs or list all users
  await assertFails(spoofedAdminDb.collection("api_logs").get());
  await assertFails(spoofedAdminDb.collection("users").get());

  // Verified admin can list all logs and manage user limits
  await assertSucceeds(realAdminDb.collection("api_logs").get());
  await assertSucceeds(realAdminDb.collection("users").get());
});
