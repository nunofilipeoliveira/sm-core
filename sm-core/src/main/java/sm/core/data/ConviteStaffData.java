package sm.core.data;

/** Pedido de convite de um elemento do staff (PUT /sm/convidarStaff/{parmTenantId}). */
public class ConviteStaffData {

	private int idStaff;
	private String user;
	private String email;

	public ConviteStaffData() {
	}

	public int getIdStaff() {
		return idStaff;
	}

	public void setIdStaff(int idStaff) {
		this.idStaff = idStaff;
	}

	public String getUser() {
		return user;
	}

	public void setUser(String user) {
		this.user = user;
	}

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

}
