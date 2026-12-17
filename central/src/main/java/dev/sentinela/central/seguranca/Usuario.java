package dev.sentinela.central.seguranca;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import io.quarkus.security.jpa.Password;
import io.quarkus.security.jpa.PasswordType;
import io.quarkus.security.jpa.Roles;
import io.quarkus.security.jpa.UserDefinition;
import io.quarkus.security.jpa.Username;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Usuário do login; a senha fica só como hash bcrypt. */
@Entity
@Table(name = "usuario")
@UserDefinition
public class Usuario extends PanacheEntityBase {

    @Id
    @Username
    @Column(name = "nome", length = 100)
    public String nome;

    @Password(PasswordType.MCF)
    @Column(name = "senha_hash", nullable = false)
    public String senhaHash;

    @Roles
    @Column(name = "papel", nullable = false, length = 50)
    public String papel;
}
