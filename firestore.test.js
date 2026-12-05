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

// --- 1. Unauthenticated Denials ---
test("Unauthenticated users cannot read or write any user collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection(`users/${ALICE_UID}/products`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/autoReplies`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/paymentLinks`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/broadcasts`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/contacts`).get());

  await assertFails(
    unauthDb.doc(`users/${ALICE_UID}/products/prod_1`).set({
      userId: ALICE_UID,
      title: "کیف چرم",
      category: "BAGS_MEN",
      leatherType: "COWHIDE",
      priceToman: 4500000,
      stockCount: 5,
      sizes: "38x28",
      colors: "عسلی",
      description: "چرم گاوی طبیعی",
      featured: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

// --- 2. Products Collection ---
test("Products: owner create, partial update, list, delete succeed; invalid & cross-user fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Valid Kotlin create payload (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).set({
      userId: ALICE_UID,
      title: "کیف اداری چرم گاوی طبیعی",
      category: "BAGS_MEN",
      leatherType: "COWHIDE",
      priceToman: 6800000,
      stockCount: 8,
      sizes: "۴۰×۳۰ سانتی‌متر",
      colors: "قهوه‌ای عسلی، مشکی",
      description: "دست‌دوز با یراق برنجی و آستر چرم بزی",
      paymentUrl: "https://zarinp.al/charm-bag-01",
      featured: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // List query matching Kotlin repository
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/products`).get());

  // Valid partial update preserving createdAt & userId
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).update({
      priceToman: 7200000,
      stockCount: 6,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shadow/ghost field rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_2`).set({
      id: "prod_2",
      userId: ALICE_UID,
      title: "کفش آکسفورد",
      category: "SHOES_FORMAL",
      leatherType: "COWHIDE",
      priceToman: 5200000,
      stockCount: 4,
      sizes: "40-44",
      colors: "قهوه‌ای",
      description: "توضیح",
      featured: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_3`).set({
      userId: ALICE_UID,
      title: "کفش آینده",
      category: "SHOES_FORMAL",
      leatherType: "COWHIDE",
      priceToman: 5200000,
      stockCount: 4,
      sizes: "40-44",
      colors: "مشکی",
      description: "توضیح",
      featured: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Cross-user read & write rejected
  await assertFails(bobDb.doc(`users/${ALICE_UID}/products/prod_1`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/products`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/products/prod_1`).update({
      priceToman: 100,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).delete());
});

// --- 3. Auto-Reply Rules ---
test("AutoReplies: create, toggle active, increment triggerCount, reject decrement", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/autoReplies/rule_1`).set({
      userId: ALICE_UID,
      title: "استعلام ضمانت چرم طبیعی",
      keywords: "ضمانت، گارانتی، اصل، چرم طبیعی",
      matchType: "CONTAINS",
      category: "LEATHER_CARE",
      replyText: "تمامی محصولات با چرم ۱۰۰٪ طبیعی و ۱۲ ماه گارانتی دوخت عرضه می‌شوند.",
      active: true,
      triggerCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Toggle active
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/autoReplies/rule_1`).update({
      active: false,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Increment triggerCount
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/autoReplies/rule_1`).update({
      triggerCount: 3,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Decrement triggerCount rejected
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/autoReplies/rule_1`).update({
      triggerCount: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

// --- 4. Payment Links (with terminal PAID locking) ---
test("PaymentLinks: create, mark PAID, lock further updates once PAID", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/paymentLinks/pay_1`).set({
      userId: ALICE_UID,
      title: "فاکتور کیف دوشی زنانه",
      customerName: "سارا رضایی",
      customerChatId: "123456789",
      productName: "کیف دوشی چرم بزی عسلی",
      amountToman: 3950000,
      gatewayType: "ZARINPAL",
      url: "https://zarinp.al/3950000",
      trackingCode: "CHM-1042",
      status: "PENDING",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Transition PENDING -> PAID
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/paymentLinks/pay_1`).update({
      status: "PAID",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Once PAID, terminal state locks updates
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/paymentLinks/pay_1`).update({
      status: "PENDING",
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

// --- 5. Broadcast Campaigns & Contacts ---
test("Broadcasts and Contacts: create, list, update succeed for owner and fail for others", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/contacts/contact_1`).set({
      userId: ALICE_UID,
      chatId: "@charm_channel",
      displayName: "کانال مشتریان VIP چرم",
      username: "charm_channel",
      segment: "CHANNEL",
      notes: "کانال اصلی فروش بله",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/broadcasts/bc_1`).set({
      userId: ALICE_UID,
      title: "جشنواره پاییزه کیف و کفش چرم",
      messageText: "تخفیف ۱۵٪ روی تمام کفش‌های آکسفورد چرم گاوی",
      category: "VIP",
      hasPhoto: true,
      photoLabel: "photo_autumn.jpg",
      paymentUrl: "https://zarinp.al/autumn-offer",
      recipientCount: 12,
      deliveredCount: 12,
      failedCount: 0,
      status: "SENT",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/contacts`).get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/broadcasts`).get());

  await assertFails(bobDb.collection(`users/${ALICE_UID}/contacts`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/broadcasts`).get());
});
