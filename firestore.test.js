const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";
const CHARLIE_UID = "charlie_uid_003";
const CONV_ID = "alice_uid_001_bob_uid_002";
const SAVED_CONV_ID = "saved_alice_uid_001";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("publicUsers").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("handles").doc("alice.kotha").get());
  await assertFails(
    unauthDb
      .collection("conversations")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      handle: "alice.kotha",
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("Private profile PII is strictly isolated to owner and validates schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "আয়েশা রহমান",
      email: "ayesha@example.com",
      handle: "ayesha.r",
      bio: "নম্রতা ও ভালোবাসা",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob cannot read or modify Alice's private PII
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      bio: "hacked",
      updatedAt: pastDate(1000),
    })
  );

  // Owner partial update works
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "আয়েশা সিদ্দিকা",
      bio: "সবসময় পাশে",
      updatedAt: pastDate(1000),
    })
  );

  // Reject immutable createdAt mutation and ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );
});

test("Public user cards and handles allow exact get but block list scraping", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("publicUsers").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "আয়েশা",
      handle: "ayesha.r",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("handles").doc("ayesha.r").set({
      uid: ALICE_UID,
      displayName: "আয়েশা",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob can look up exact handle & public card
  await assertSucceeds(bobDb.collection("handles").doc("ayesha.r").get());
  await assertSucceeds(bobDb.collection("publicUsers").doc(ALICE_UID).get());

  // Blanket list scraping is denied
  await assertFails(bobDb.collection("handles").get());
  await assertFails(bobDb.collection("publicUsers").get());

  // Bob cannot hijack Alice's handle
  await assertFails(
    bobDb.collection("handles").doc("ayesha.r").update({
      displayName: "Hijacked",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(bobDb.collection("handles").doc("ayesha.r").delete());
});

test("Contacts subcollection is strictly owner-scoped including empty list query", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Empty list query works for owner
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("contacts").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("contacts").get()
  );

  const created = pastDate(5000);
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("contacts")
      .doc(BOB_UID)
      .set({
        contactUid: BOB_UID,
        displayName: "রাফি আহমেদ",
        handle: "rafi.a",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Bob cannot read Alice's saved contacts
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("contacts")
      .doc(BOB_UID)
      .get()
  );
});

test("Conversations and messages enforce member isolation, reactions, edits, and query filters", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(8000);

  // Members can check existence (.get()) of their own not-yet-created conversation IDs; outsiders cannot
  await assertSucceeds(aliceDb.collection("conversations").doc(CONV_ID).get());
  await assertSucceeds(aliceDb.collection("conversations").doc(SAVED_CONV_ID).get());
  await assertFails(charlieDb.collection("conversations").doc(CONV_ID).get());
  await assertFails(charlieDb.collection("conversations").doc(SAVED_CONV_ID).get());

  // Alice creates a 1:1 conversation with Bob
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).set({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "আয়েশা", [BOB_UID]: "রাফি" },
      memberHandles: { [ALICE_UID]: "ayesha.r", [BOB_UID]: "rafi.a" },
      kind: "direct",
      lastMessageText: "",
      lastMessageSenderId: "",
      lastMessageAt: created,
      createdBy: ALICE_UID,
      unreadBy: [],
      pinnedBy: [],
      mutedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered Kotlin query succeeds; unfiltered query fails
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(aliceDb.collection("conversations").get());

  // Charlie cannot read or join the conversation
  await assertFails(charlieDb.collection("conversations").doc(CONV_ID).get());
  await assertFails(
    charlieDb.collection("conversations").doc(CONV_ID).update({
      pinnedBy: [CHARLIE_UID],
      updatedAt: pastDate(1000),
    })
  );

  // Alice sends a message
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .set({
        conversationId: CONV_ID,
        senderId: ALICE_UID,
        memberUids: [ALICE_UID, BOB_UID],
        text: "কেমন আছো?",
        messageType: "text",
        createdAt: pastDate(4000),
        updatedAt: pastDate(4000),
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_future")
      .set({
        conversationId: CONV_ID,
        senderId: ALICE_UID,
        memberUids: [ALICE_UID, BOB_UID],
        text: "Future message",
        messageType: "text",
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
  );

  // Reject @DocumentId `id` field inside payload
  await assertFails(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_bad_id")
      .set({
        id: "msg_bad_id",
        conversationId: CONV_ID,
        senderId: ALICE_UID,
        memberUids: [ALICE_UID, BOB_UID],
        text: "Has forbidden id",
        messageType: "text",
        createdAt: pastDate(2000),
        updatedAt: pastDate(2000),
      })
  );

  // Alice updates conversation preview
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).update({
      lastMessageText: "কেমন আছো?",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: pastDate(3000),
      unreadBy: [BOB_UID],
      updatedAt: pastDate(3000),
    })
  );

  // Bob lists messages with matching filter
  await assertSucceeds(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );

  // Charlie cannot read Alice's messages directly, unfiltered, or by spoofing Alice's UID filter
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );

  // Bob can react to Alice's message, NOT edit text or delete it
  await assertSucceeds(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .update({
        reaction: "❤️",
        updatedAt: pastDate(1000),
      })
  );
  await assertFails(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .update({
        text: "Tampered text",
        edited: true,
        updatedAt: pastDate(1000),
      })
  );
  await assertFails(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .delete()
  );

  // Alice can edit and delete her own message
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .update({
        text: "কেমন আছো, রাফি?",
        edited: true,
        updatedAt: pastDate(500),
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("msg_001")
      .delete()
  );

  // Saved conversation can be deleted by owner; direct conversation cannot
  await assertFails(aliceDb.collection("conversations").doc(CONV_ID).delete());
  await assertSucceeds(
    aliceDb.collection("conversations").doc(SAVED_CONV_ID).set({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "সংরক্ষিত নোট" },
      memberHandles: { [ALICE_UID]: "ayesha.r" },
      kind: "saved",
      lastMessageText: "",
      lastMessageSenderId: "",
      lastMessageAt: created,
      createdBy: ALICE_UID,
      unreadBy: [],
      pinnedBy: [ALICE_UID],
      mutedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.collection("conversations").doc(SAVED_CONV_ID).delete()
  );
});

test("Private phoneNumber stays owner-only and enforces max length", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "আয়েশা",
      handle: "ayesha.r",
      phoneNumber: "+8801712345678",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Oversized phoneNumber rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      phoneNumber: "123456789012345678901",
      updatedAt: pastDate(1000),
    })
  );

  // Bob cannot read Alice's private profile phoneNumber
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());

  // PublicUsers rejects phoneNumber ghost field
  await assertFails(
    aliceDb.collection("publicUsers").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "আয়েশা",
      handle: "ayesha.r",
      phoneNumber: "+8801712345678",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner-only contact phoneNumber allowed, cross-user denied
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("contacts")
      .doc(BOB_UID)
      .set({
        contactUid: BOB_UID,
        displayName: "রাফি",
        handle: "rafi.a",
        phoneNumber: "+8801812345678",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("contacts")
      .doc(BOB_UID)
      .update({
        phoneNumber: "+8801911111111",
        updatedAt: pastDate(1000),
      })
  );
});

test("Personal call logs and conversation call signaling enforce strict isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(8000);

  // Personal call logs: empty list works for owner, denied for other user
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("calls").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("calls").get()
  );

  // Create dialer log and update status + duration
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("calls")
      .doc("log_001")
      .set({
        peerName: "রাফি",
        phoneNumber: "+8801712345678",
        callType: "dialer",
        direction: "outgoing",
        status: "dialed",
        durationSeconds: 0,
        createdAt: pastDate(4000),
        updatedAt: pastDate(4000),
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("calls")
      .doc("log_001")
      .update({
        status: "completed",
        durationSeconds: 45,
        updatedAt: pastDate(1000),
      })
  );
  // Reject invalid duration
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("calls")
      .doc("log_001")
      .update({
        durationSeconds: -5,
        updatedAt: pastDate(500),
      })
  );
  // Bob cannot read or delete Alice's call log
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("calls").doc("log_001").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("calls").doc("log_001").delete()
  );

  // Setup conversation for signaling
  await assertSucceeds(
    aliceDb.collection("conversations").doc(CONV_ID).set({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "আয়েশা", [BOB_UID]: "রাফি" },
      memberHandles: { [ALICE_UID]: "ayesha.r", [BOB_UID]: "rafi.a" },
      kind: "direct",
      lastMessageText: "",
      lastMessageSenderId: "",
      lastMessageAt: created,
      createdBy: ALICE_UID,
      unreadBy: [],
      pinnedBy: [],
      mutedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Call event messageType: 'call' allowed
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("messages")
      .doc("call_msg_001")
      .set({
        conversationId: CONV_ID,
        senderId: ALICE_UID,
        memberUids: [ALICE_UID, BOB_UID],
        text: "ভয়েস কল শুরু হয়েছে",
        messageType: "call",
        createdAt: pastDate(3000),
        updatedAt: pastDate(3000),
      })
  );

  // Reject creating call signal with non-ringing status
  await assertFails(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_bad")
      .set({
        conversationId: CONV_ID,
        memberUids: [ALICE_UID, BOB_UID],
        callerId: ALICE_UID,
        callerName: "আয়েশা",
        calleeId: BOB_UID,
        callType: "audio",
        status: "answered",
        createdAt: pastDate(2000),
        updatedAt: pastDate(2000),
      })
  );

  // Valid ringing call signal created by Alice
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .set({
        conversationId: CONV_ID,
        memberUids: [ALICE_UID, BOB_UID],
        callerId: ALICE_UID,
        callerName: "আয়েশা",
        calleeId: BOB_UID,
        callType: "video",
        status: "ringing",
        createdAt: pastDate(2000),
        updatedAt: pastDate(2000),
      })
  );

  // Bob can list matching memberUids calls and update status
  await assertSucceeds(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertSucceeds(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .update({
        status: "answered",
        updatedAt: pastDate(1000),
      })
  );

  // Bob cannot mutate callerName or delete Alice's signal
  await assertFails(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .update({
        callerName: "Spoofed",
        status: "ended",
        updatedAt: pastDate(500),
      })
  );
  await assertFails(
    bobDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .delete()
  );

  // Charlie cannot read, spoof list, or update call signals
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(
    charlieDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .update({
        status: "declined",
        updatedAt: pastDate(500),
      })
  );

  // Caller can delete own signal
  await assertSucceeds(
    aliceDb
      .collection("conversations")
      .doc(CONV_ID)
      .collection("calls")
      .doc("sig_001")
      .delete()
  );
});

test("FCM device tokens are strictly owner-only and validate schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);
  const validToken = "fcm_test_token_1234567890_abcdef";

  // Owner can list empty devices subcollection; other user cannot
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );

  // Reject short token, invalid platform, and ghost field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .set({
        fcmToken: "short",
        platform: "android",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .set({
        fcmToken: validToken,
        platform: "ios",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .set({
        fcmToken: validToken,
        platform: "android",
        isAdmin: true,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Owner creates, reads, and updates own device token
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .set({
        fcmToken: validToken,
        platform: "android",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .update({
        fcmToken: "fcm_rotated_token_9876543210_xyz",
        updatedAt: pastDate(1000),
      })
  );

  // Bob cannot read, create, update, or delete Alice's device tokens
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("bob_injected")
      .set({
        fcmToken: validToken,
        platform: "android",
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .update({
        fcmToken: "fcm_hijacked_token_000000000000",
        updatedAt: pastDate(500),
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .delete()
  );

  // Owner can delete own device token
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("devices")
      .doc("android_primary")
      .delete()
  );
});

test("App update config /appConfig/latest is read-only for signed-in users and blocks list/writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Unauthenticated cannot read
  await assertFails(unauthDb.collection("appConfig").doc("latest").get());

  // Signed-in can get /appConfig/latest even when doc does not exist yet
  await assertSucceeds(aliceDb.collection("appConfig").doc("latest").get());

  // Other config IDs, list queries, and all client writes are denied
  await assertFails(aliceDb.collection("appConfig").doc("other").get());
  await assertFails(aliceDb.collection("appConfig").get());
  await assertFails(
    aliceDb.collection("appConfig").doc("latest").set({
      latestVersionCode: 2,
      latestVersionName: "1.1",
      minSupportedVersionCode: 1,
      downloadUrl: "https://example.com/app",
      releaseNotes: "Test",
    })
  );

  // Seed via admin context and verify signed-in read works while update/delete fail
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("appConfig").doc("latest").set({
      latestVersionCode: 2,
      latestVersionName: "1.1",
      minSupportedVersionCode: 1,
      downloadUrl: "https://example.com/app",
      releaseNotes: "Bug fixes",
    });
  });

  await assertSucceeds(aliceDb.collection("appConfig").doc("latest").get());
  await assertFails(
    aliceDb.collection("appConfig").doc("latest").update({
      latestVersionCode: 99,
    })
  );
  await assertFails(aliceDb.collection("appConfig").doc("latest").delete());
});


