# Migration: Convert lowercase status values to uppercase for GenerationJobStatus enum
# Run this in MongoDB shell or mongosh after deploying the backend with @ReadingConverter
#
# db.roadmap_generation_jobs.updateMany(
#   { status: { $in: ["pending", "processing", "completed", "failed"] } },
#   [{ $set: { status: { $toUpper: "$status" } } }]
# )
#
# After running, you can remove the MongoConverterConfig in the next deployment.
