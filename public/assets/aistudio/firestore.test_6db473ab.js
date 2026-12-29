const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_user_1";
const CREW_UID = "crew_user_2";
const OUTSIDER_UID = "outsider_user_3";
const CHANNEL_ID = "ch_dhaka_ops";
const INVITE_CODE = "RT-DHAKA9988";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowPast() {
  return new Date(Date.now() - 2000);
}

function channelPayload(ownerUid = ADMIN_UID, ts = nowPast()) {
  return {
    channelCode: "DHAKA1",
    channelName: "Dhaka Delivery Hub",
    createdByUid: ownerUid,
    channelPassphrase: "relay2026strong",
    inviteCode: INVITE_CODE,
    pinnedLinkTitle: "Daily Orders",
    pinnedLinkUrl: "https://example.com/orders",
    scheduleEnabled: true,
    scheduleStartMin: 480,
    scheduleEndMin: 1320,
    scheduleDaysMask: 127,
    scheduleOverride: "AUTO",
    createdAt: ts,
    updatedAt: ts,
  };
}

function memberPayload(uid, role, phone, ts = nowPast(), inviteCode = undefined) {
  const doc = {
    uid,
    displayName: role === "ADMIN" ? "Rahim Admin" : "Karim Crew",
    phoneE164: phone,
    role,
    muted: false,
    status: "Available",
    joinedAt: ts,
    updatedAt: ts,
  };
  if (inviteCode !== undefined) doc.inviteCode = inviteCode;
  return doc;
}

function invitePayload(ownerUid = ADMIN_UID, ts = nowPast()) {
  return {
    channelId: CHANNEL_ID,
    channelCode: "DHAKA1",
    channelName: "Dhaka Delivery Hub",
    channelPassphrase: "relay2026strong",
    createdByUid: ownerUid,
    active: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

async function seedChannelWithAdmin() {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const ts = nowPast();
  const batch = adminDb.batch();
  batch.set(adminDb.collection("channels").doc(CHANNEL_ID), channelPayload(ADMIN_UID, ts));
  batch.set(
    adminDb.collection("channels").doc(CHANNEL_ID).collection("members").doc(ADMIN_UID),
    memberPayload(ADMIN_UID, "ADMIN", "+8801712345678", ts)
  );
  batch.set(adminDb.collection("invites").doc(INVITE_CODE), invitePayload(ADMIN_UID, ts));
  await batch.commit();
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ADMIN_UID).get());
  await assertFails(unauth.collection("channels").doc(CHANNEL_ID).get());
  await assertFails(unauth.collection("invites").doc(INVITE_CODE).get());
  await assertFails(unauth.collection("channels").doc(CHANNEL_ID).set(channelPayload()));
});

test("User profile: owner-isolated, validates BD phone, blocks invalid phone and extra fields", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const otherDb = testEnv.authenticatedContext(CREW_UID).firestore();
  const ts = nowPast();

  await assertSucceeds(
    adminDb.collection("users").doc(ADMIN_UID).set({
      uid: ADMIN_UID,
      email: "admin@example.com",
      displayName: "Rahim",
      phoneE164: "+8801712345678",
      activeChannelId: CHANNEL_ID,
      role: "ADMIN",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Cross-user PII read/write denied
  await assertFails(otherDb.collection("users").doc(ADMIN_UID).get());
  await assertFails(otherDb.collection("users").doc(ADMIN_UID).update({ displayName: "Hack" }));

  // Invalid phone denied
  await assertFails(
    otherDb.collection("users").doc(CREW_UID).set({
      uid: CREW_UID,
      email: "crew@example.com",
      displayName: "Karim",
      phoneE164: "+15551234567",
      activeChannelId: CHANNEL_ID,
      role: "CREW",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Ghost field denied
  await assertFails(
    otherDb.collection("users").doc(CREW_UID).set({
      uid: CREW_UID,
      email: "crew@example.com",
      displayName: "Karim",
      phoneE164: "+8801812345678",
      activeChannelId: CHANNEL_ID,
      role: "CREW",
      isSuperAdmin: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Channel creation atomically grants ADMIN; Crew joins only with valid invite and cannot escalate", async () => {
  await seedChannelWithAdmin();

  const crewDb = testEnv.authenticatedContext(CREW_UID).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
  const ts = nowPast();

  // Crew can look up specific invite code, NOT list invites
  await assertSucceeds(crewDb.collection("invites").doc(INVITE_CODE).get());
  await assertFails(crewDb.collection("invites").get());

  // Crew cannot join as ADMIN via invite
  await assertFails(
    crewDb
      .collection("channels")
      .doc(CHANNEL_ID)
      .collection("members")
      .doc(CREW_UID)
      .set(memberPayload(CREW_UID, "ADMIN", "+8801812345678", ts, INVITE_CODE))
  );

  // Crew joins validly as CREW with active invite
  await assertSucceeds(
    crewDb
      .collection("channels")
      .doc(CHANNEL_ID)
      .collection("members")
      .doc(CREW_UID)
      .set(memberPayload(CREW_UID, "CREW", "+8801812345678", ts, INVITE_CODE))
  );

  // Crew can read channel and members list, outsider cannot
  await assertSucceeds(crewDb.collection("channels").doc(CHANNEL_ID).get());
  await assertSucceeds(crewDb.collection("channels").doc(CHANNEL_ID).collection("members").get());
  await assertFails(outsiderDb.collection("channels").doc(CHANNEL_ID).get());
  await assertFails(outsiderDb.collection("channels").doc(CHANNEL_ID).collection("members").get());

  // Crew cannot self-promote or unmute themselves
  await assertFails(
    crewDb
      .collection("channels")
      .doc(CHANNEL_ID)
      .collection("members")
      .doc(CREW_UID)
      .update({ role: "ADMIN", updatedAt: nowPast() })
  );
  await assertFails(
    crewDb
      .collection("channels")
      .doc(CHANNEL_ID)
      .collection("members")
      .doc(CREW_UID)
      .update({ muted: true, updatedAt: nowPast() })
  );
});

test("Admin-only pinned link, schedule, unsafe URL blocking, and member mute", async () => {
  await seedChannelWithAdmin();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const crewDb = testEnv.authenticatedContext(CREW_UID).firestore();

  await assertSucceeds(
    crewDb
      .collection("channels")
      .doc(CHANNEL_ID)
      .collection("members")
      .doc(CREW_UID)
      .set(memberPayload(CREW_UID, "CREW", "+8801912345678", nowPast(), INVITE_CODE))
  );

  // Crew CANNOT update pinned link or schedule
  await assertFails(
    crewDb.collection("channels").doc(CHANNEL_ID).update({
      pinnedLinkTitle: "Evil Link",
      pinnedLinkUrl: "https://evil.example",
      updatedAt: nowPast(),
    })
  );
  await assertFails(
    crewDb.collection("channels").doc(CHANNEL_ID).update({
      scheduleOverride: "FORCE_OFF",
      updatedAt: nowPast(),
    })
  );

  // Admin CAN update pinned link and schedule with valid https URL
  await assertSucceeds(
    adminDb.collection("channels").doc(CHANNEL_ID).update({
      pinnedLinkTitle: "Order Portal",
      pinnedLinkUrl: "https://orders.example.com/live",
      updatedAt: nowPast(),
    })
  );
  await assertSucceeds(
    adminDb.collection("channels").doc(CHANNEL_ID).update({
      scheduleEnabled: true,
      scheduleStartMin: 540,
      scheduleEndMin: 1200,
      scheduleDaysMask: 63,
      scheduleOverride: "FORCE_ON",
      updatedAt: nowPast(),
    })
  );

  // Admin CANNOT publish javascript: URL
  await assertFails(
    adminDb.collection("channels").doc(CHANNEL_ID).update({
      pinnedLinkTitle: "Bad",
      pinnedLinkUrl: "javascript:alert(1)",
      updatedAt: nowPast(),
    })
  );

  // Admin CAN mute Crew member
  await assertSucceeds(
    adminDb
      .collection("channels")
      .doc(CHANNEL_ID)
      .collection("members")
      .doc(CREW_UID)
      .update({ muted: true, updatedAt: nowPast() })
  );

  // Future timestamp rejected
  await assertFails(
    adminDb.collection("channels").doc(CHANNEL_ID).update({
      scheduleOverride: "AUTO",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});
