/**
 * ROADMAP-AI-DB -- tai lieu MongoDB theo code Roadmap AI Service.
 * Xem truc quan tu thu muc goc StudyMap:
 *   node roadmap-ai-service/src/main/resources/db/mongo/roadmap-ai-db.js
 * Chi xem tong quan:
 *   node roadmap-ai-service/src/main/resources/db/mongo/roadmap-ai-db.js --summary
 *
 * Chi in tai lieu: KHONG ket noi/sua database, tao index hay chen job gia.
 * Khong phai SQL, migration, backup hay ban export document. Spring Boot
 * khong tu dong chay file nay. Khong ap dat MongoDB JSON Schema validator.
 *
 * Nguon: com/techmap/aiservice/entity/{RoadmapGenerationJob,JobStep}.java,
 * entity/roadmap/*.java, enums/*.java, config/MongoConverterConfig.java,
 * service/RoadmapGenerationJobService.java va repository/*.java.
 * Snapshot MongoDB doi chieu ngay 2026-10-22: 4 collections, 0 documents.
 *
 * Java enum thuong luu bang ten String; Instant/Date -> BSON Date.
 * @Id String co the duoc Spring Data chuyen thanh ObjectId neu hop le;
 * @MongoId String cua BaseDocument giu String. Khong gia dinh tat ca ID la UUID.
 * _class co the duoc Spring Data them vao. Default Java/Lombok khong phai
 * server-side default. Cac field khong co gia tri co the vang mat/null.
 */

const index = (name, key, options = {}) => ({ name, key, ...options });
const baseDocument = {
  _id: "String -- @MongoId; Java id",
  created_date: "Date -- @CreatedDate",
  updated_date: "Date -- @LastModifiedDate",
  is_deleted: "Boolean -- gia tri khoi tao Java false"
};

const database = {
  name: "roadmap-ai-db",
  engine: "MongoDB 7",
  container: "memap-mongo",
  uri: {
    docker: "mongodb://mongodb:27017/roadmap-ai-db?directConnection=true",
    local: "mongodb://localhost:27017/roadmap-ai-db?directConnection=true"
  },
  enums: {
    GenerationJobStatus: ["PENDING", "PROCESSING", "COMPLETED", "FAILED"],
    StepStatus: ["PENDING", "PROCESSING", "COMPLETED", "FAILED", "SKIPPED"],
    StepType: ["RESEARCH", "STRUCTURE", "LAYOUT", "CONTENT_EXPANSION"],
    EAIScope: ["NODE", "ROADMAP", "LEARNING", "GLOBAL"],
    EAIMode: ["CHAT", "SUMMARY", "QUIZ", "GENERATE"],
    EAccessStatusRoadmap: ["PUBLIC", "GROUP", "ALL"],
    ENodeType: ["NO_TOPIC_NODE", "TOPIC_NODE"],
    ERoadMapPermission: ["EDIT", "VIEW", "OWNER"]
  },
  stepOrder: { RESEARCH: 1, STRUCTURE: 2, LAYOUT: 3, CONTENT_EXPANSION: 4 },
  supportedModes: {
    NODE: ["CHAT", "GENERATE"],
    ROADMAP: ["CHAT", "SUMMARY", "QUIZ", "GENERATE"],
    LEARNING: ["QUIZ"],
    GLOBAL: ["CHAT"]
  },
  embedded: {
    Node: {
      nodeId: "String", label: "String", content: "String", nodeType: "String enum ENodeType",
      resources: "ResourceNode[]", style: "Object -- Map<String,Object>"
    },
    Edge: {
      edgeId: "String", source: "String -- nodeId", target: "String -- nodeId",
      style: "Object -- Map<String,Object>"
    },
    ResourceNode: { title: "String", url: "String" },
    RoadMapAccessPermission: {
      userId: "String", permission: "String enum ERoadMapPermission -- @Builder.Default VIEW"
    }
  },
  collections: {
    roadmap_generation_jobs: {
      source: "entity/RoadmapGenerationJob.java",
      description: "Job tao roadmap: request, trang thai pipeline, ket qua, loi va retry.",
      fields: {
        _id: "String trong Java -- @Id; ID Mongo khac jobId",
        jobId: "String -- ID nghiep vu job; @Indexed(unique=true)",
        userId: "String -- ID nguoi yeu cau; @Indexed",
        scope: "String -- service tao job voi ROADMAP; entity khong khai bao enum",
        mode: "String -- service tao job voi GENERATE; entity khong khai bao enum",
        topic: "String",
        description: "String",
        maxNodes: "Integer",
        roadmapCategoryId: "String",
        status: "String enum GenerationJobStatus -- @Indexed",
        progress: "Integer",
        currentStepOrder: "Integer",
        result: "Object -- Map<String,Object>; cau truc ket qua linh hoat",
        errorCode: "String",
        errorMessage: "String",
        retryCount: "Integer",
        lastRetryAt: "Instant -> Date",
        createdAt: "Instant -> Date -- @Indexed; nghiep vu gan gia tri, khong co @CreatedDate",
        updatedAt: "Instant -> Date -- nghiep vu gan gia tri, khong co @LastModifiedDate",
        completedAt: "Instant -> Date",
        expireAt: "Instant -> Date -- khai bao TTL expireAfterSeconds=0"
      },
      declaredIndexes: [
        index("jobId_1", { jobId: 1 }, { unique: true }),
        index("userId_1", { userId: 1 }),
        index("status_1", { status: 1 }),
        index("createdAt_1", { createdAt: 1 }),
        index("expireAt_1", { expireAt: 1 }, { expireAfterSeconds: 0 }),
        index("user_created_idx", { userId: 1, createdAt: -1 }),
        index("user_active_job_idx", { userId: 1, status: 1 })
      ],
      notes: [
        "createJob tao PENDING, scope ROADMAP, mode GENERATE va expireAt = thoi diem tao + 30 ngay.",
        "TTL=0 nghia la het han theo moc expireAt neu index duoc tao; live snapshot CHUA co index nay.",
        "MongoConverterConfig co reading converter doc GenerationJobStatus khong phan biet hoa/thuong.",
        "Repository tim theo jobId, phan trang theo userId va loc theo userId/status."
      ]
    },
    job_steps: {
      source: "entity/JobStep.java",
      description: "Tung buoc pipeline cua job, input/output, trang thai va xac nhan.",
      fields: {
        _id: "String trong Java -- @Id",
        jobId: "String -- ID nghiep vu RoadmapGenerationJob.jobId; @Indexed",
        stepOrder: "int -- thu tu buoc",
        stepType: "String enum StepType",
        status: "String enum StepStatus",
        input: "Object -- Map<String,Object>",
        output: "Object -- Map<String,Object>",
        acknowledged: "boolean -- @Builder.Default false",
        errorCode: "String",
        errorMessage: "String",
        startedAt: "Instant -> Date",
        completedAt: "Instant -> Date",
        createdAt: "Instant -> Date -- khong co @CreatedDate",
        updatedAt: "Instant -> Date -- khong co @LastModifiedDate"
      },
      declaredIndexes: [
        index("jobId_1", { jobId: 1 }),
        index("job_step_order_idx", { jobId: 1, stepOrder: 1 })
      ],
      notes: [
        "Khong co unique jobId+stepOrder hoac TTL cho job_steps trong entity.",
        "Repository liet ke theo jobId sap xep stepOrder tang dan; tim theo jobId/stepType hoac id/jobId."
      ]
    },
    RoadMap: {
      source: "entity/roadmap/RoadMap.java extends BaseDocument",
      description: "Document roadmap ma AI service doc/ghi trong database rieng cua AI.",
      fields: {
        ...baseDocument,
        ownerId: "String -- ID chu so huu",
        name: "String",
        description: "String",
        nodes: "Node[] -- @Builder.Default []",
        edges: "Edge[] -- @Builder.Default []",
        scope: "String enum EAccessStatusRoadmap -- @Builder.Default GROUP",
        permissions: "RoadMapAccessPermission[] -- @Builder.Default []",
        category: "DBRef -> RoadMapCategory._id"
      },
      declaredIndexes: [],
      notes: [
        "Day la roadmap-ai-db.RoadMap, KHAC collection RoadMap cua roadmap-db.",
        "Entity AI nay khong co imageUrl/creationSource/resources nhu entity RoadMap o Roadmap Service.",
        "EAccessStatusRoadmap co API code PUBLIC=2, GROUP=3, ALL=4; khong tu suy ra DB luu code so."
      ]
    },
    RoadMapCategory: {
      source: "entity/roadmap/RoadmapCategory.java extends BaseDocument",
      description: "Danh muc roadmap trong MongoDB cua AI.",
      fields: { ...baseDocument, name: "String -- @Indexed(unique=true)", description: "String" },
      declaredIndexes: [index("name_1", { name: 1 }, { unique: true })],
      notes: ["category trong RoadMap duoc anh xa DBRef; MongoDB khong enforce foreign key."]
    }
  },
  relationships: [
    "job_steps.jobId -> roadmap_generation_jobs.jobId (logic, KHONG phai _id/DBRef).",
    "roadmap_generation_jobs.roadmapCategoryId -> RoadMapCategory._id (logic).",
    "RoadMap.category --DBRef--> RoadMapCategory._id.",
    "RoadMap.nodes, edges, permissions va Node.resources la embedded documents.",
    "Edge.source/target -> RoadMap.nodes.nodeId (logic).",
    "userId/ownerId tham chieu nguoi dung qua Profile/Keycloak (logic).",
    "result/input/output la Object linh hoat; khong ap dat schema snapshot chua co trong entity."
  ],
  nonPersistentModels: {
    note: "Cac model sau KHONG khai bao Mongo @Document; khong tao collection cho chung.",
    "quiz.Option": { id: "int", text: "String", correct: "boolean" },
    "quiz.Question": { questionText: "String", options: "quiz.Option[]" },
    "quiz.QuestionList": { questions: "quiz.Question[]" },
    User: "Model Java extends chat.BaseEntity; khong co @Document/@Entity tren class User."
  },
  otherStorage: {
    postgresql: {
      container: "memap-postgres", database: "profile-db", jpaSchema: "ai", vectorSchema: "ai",
      tables: ["ai.chat_sessions", "ai.chat_messages", "ai.vector_store"],
      note: "Chat memory JDBC cung dung PostgreSQL, khong phai MongoDB. File nay khong phai schema SQL cua phan chat/vector."
    },
    redis: { database: 0, usage: "Cache va Redis Streams; khong phai collection MongoDB." }
  },
  indexPolicy: [
    "declaredIndexes la khai bao @Indexed/@CompoundIndex, khong phai danh sach index da tao tren DB.",
    "Source hien tai khong bat auto-index-creation. Ngoai le: config/AiCreditChargeIndexInitializer tao index cho ai_credit_charges luc khoi dong (referenceId unique), vi chong dung lai khoa yeu cau phu thuoc vao no.",
    "Live snapshot chi co _id_ tren moi collection. _id_ la unique index mac dinh cua MongoDB.",
    "File chi mo ta, khong tu tao unique/TTL index va khong tu xoa job het han."
  ],
  liveSnapshot: {
    capturedOn: "2026-10-22",
    database: "roadmap-ai-db",
    collections: {
      roadmap_generation_jobs: { documents: 0, options: {}, indexes: [index("_id_", { _id: 1 })] },
      job_steps: { documents: 0, options: {}, indexes: [index("_id_", { _id: 1 })] },
      RoadMap: { documents: 0, options: {}, indexes: [index("_id_", { _id: 1 })] },
      RoadMapCategory: { documents: 0, options: {}, indexes: [index("_id_", { _id: 1 })] }
    }
  }
};

if (typeof module !== "undefined") module.exports = database;

if (typeof require !== "undefined" && require.main === module) {
  console.log(`${database.name} | ${database.engine} | ${database.container}`);
  console.log(`Snapshot: ${database.liveSnapshot.capturedOn} (khong phai truy van realtime)`);
  console.table(Object.entries(database.collections).map(([collection, definition]) => ({
    collection,
    fields: Object.keys(definition.fields).length,
    documents: database.liveSnapshot.collections[collection].documents,
    declaredIndexes: definition.declaredIndexes.length,
    liveIndexes: database.liveSnapshot.collections[collection].indexes.length
  })));
  if (!process.argv.includes("--summary")) {
    console.log("\nEnums:", database.enums);
    console.log("\nPipeline order:", database.stepOrder);
    console.log("\nSupported modes:", database.supportedModes);
    for (const [collection, definition] of Object.entries(database.collections)) {
      console.log(`\n=== ${collection} (${definition.source}) ===`);
      console.log(definition.description);
      console.table(Object.entries(definition.fields).map(([field, type]) => ({ field, type })));
      console.log("Annotation indexes:", JSON.stringify(definition.declaredIndexes, null, 2));
      console.log("Live indexes:", JSON.stringify(database.liveSnapshot.collections[collection].indexes, null, 2));
      definition.notes.forEach(note => console.log("Note:", note));
    }
    for (const [name, fields] of Object.entries(database.embedded)) {
      console.log(`\n=== Embedded: ${name} ===`);
      console.table(Object.entries(fields).map(([field, type]) => ({ field, type })));
    }
    console.log("\nRelationships:", database.relationships);
    console.log("\nNon-persistent models:", database.nonPersistentModels);
    console.log("\nOther storage:", database.otherStorage);
    console.log("\nIndex policy:", database.indexPolicy);
  }
}
