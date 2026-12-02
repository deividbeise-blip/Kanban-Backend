-- Permite cancelar convites pendentes (status CANCELED) sem apagar a linha.
-- IF EXISTS: bancos antigos que receberam a V1 como baseline podem não ter a constraint.
ALTER TABLE team_invitations DROP CONSTRAINT IF EXISTS ck_team_invitations_status;

ALTER TABLE team_invitations
    ADD CONSTRAINT ck_team_invitations_status
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'CANCELED'));
