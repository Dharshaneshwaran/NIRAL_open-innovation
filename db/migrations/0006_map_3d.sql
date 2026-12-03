-- 3D team map (docs/architecture/10-visualizer.md): the worker lays items out in 3D with UMAP.
-- Additive and nullable: clients that read only x/y keep working; rows get z on the next map run.
ALTER TABLE items ADD COLUMN map_z real;
ALTER TABLE clusters ADD COLUMN center_z real;
