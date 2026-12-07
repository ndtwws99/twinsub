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

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

function validProjectPayload(uid, ts) {
  return {
    userId: uid,
    title: "Interstellar Trailer",
    sourceLang: "EN",
    targetLang: "VI",
    style: "NATURAL",
    contextNote: "Sci-fi drama, emotional tone",
    format: "SRT",
    cueCount: 2,
    translatedCount: 2,
    rawSrt: "1\n00:00:01,000 --> 00:00:03,000\nWe used to look up at the sky.",
    translatedSrt: "1\n00:00:01,000 --> 00:00:03,000\nChúng ta từng ngước nhìn bầu trời.",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validGlossaryPayload(uid, ts) {
  return {
    userId: uid,
    sourceTerm: "Sensei",
    targetTerm: "Thầy",
    category: "PRONOUN",
    note: "Respectful student-to-teacher address",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validHistoryPayload(uid, ts) {
  return {
    userId: uid,
    sourceText: "Break a leg tonight!",
    translatedText: "Chúc tối nay diễn thật xuất sắc nhé!",
    sourceLang: "EN",
    targetLang: "VI",
    style: "CASUAL",
    notes: "Idiom meaning good luck before a performance.",
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("glossary").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("history").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").set(
      validProjectPayload(ALICE_UID, now)
    )
  );
});

test("Owner can create, list, get, partially update, and delete subtitle projects", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const projectRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1");

  await assertSucceeds(projectRef.set(validProjectPayload(ALICE_UID, created)));
  await assertSucceeds(projectRef.get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("projects").get());

  // Partial update mirroring Kotlin SubtitleProjectRepository.updateProject
  await assertSucceeds(
    projectRef.update({
      title: "Interstellar Official Trailer",
      translatedCount: 2,
      translatedSrt: "1\n00:00:01,000 --> 00:00:03,000\nTa từng ngước nhìn lên bầu trời.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    projectRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject shadow/ghost field injection (Red Team test)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_ghost").set({
      ...validProjectPayload(ALICE_UID, created),
      id: "proj_ghost",
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_future").set(
      validProjectPayload(ALICE_UID, new Date(Date.now() + 60000))
    )
  );

  // Reject invalid style enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_bad_style").set({
      ...validProjectPayload(ALICE_UID, created),
      style: "INVALID_STYLE",
    })
  );

  await assertSucceeds(projectRef.delete());
});

test("Cross-user access to projects, glossary, and history is strictly denied", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").set(
      validProjectPayload(BOB_UID, created)
    );
    await db.collection("users").doc(BOB_UID).collection("glossary").doc("bob_term").set(
      validGlossaryPayload(BOB_UID, created)
    );
    await db.collection("users").doc(BOB_UID).collection("history").doc("bob_hist").set(
      validHistoryPayload(BOB_UID, created)
    );
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("projects").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("projects").doc("bob_proj").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("glossary").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("history").get());
});

test("Owner can CRUD glossary terms and quick translation history", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const termRef = aliceDb.collection("users").doc(ALICE_UID).collection("glossary").doc("term_1");
  await assertSucceeds(termRef.set(validGlossaryPayload(ALICE_UID, created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("glossary").get());
  await assertSucceeds(
    termRef.update({
      targetTerm: "Sư phụ",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(termRef.delete());

  const histRef = aliceDb.collection("users").doc(ALICE_UID).collection("history").doc("hist_1");
  await assertSucceeds(histRef.set(validHistoryPayload(ALICE_UID, created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("history").get());
  await assertSucceeds(histRef.delete());
});
