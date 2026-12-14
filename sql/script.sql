-- ============================================================================
-- gatekeeper - PostgreSQL schema
-- Identity service: users, applications, OAuth2 clients and access grants.
-- The database only stores data: all business rules live in the backend.
-- ============================================================================

CREATE SCHEMA gatekeeper;
SET search_path TO gatekeeper;

-- Search ignores accents (e.g. "jose" finds "José"). In public so queries can call
-- unaccent() without a schema prefix.
CREATE EXTENSION IF NOT EXISTS unaccent SCHEMA public;
