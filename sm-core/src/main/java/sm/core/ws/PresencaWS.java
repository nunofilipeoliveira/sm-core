package sm.core.ws;

import java.util.ArrayList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import sm.core.data.PresencaData;
import sm.core.data.UtilizadorData;
import jakarta.servlet.http.HttpServletRequest;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.DashboardHelper;
import sm.core.helper.LoginHelper;
import sm.core.helper.PermissaoHelper;
import sm.core.helper.PresencaHelper;
import sm.core.security.AcessoNegadoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;
import sm.core.security.TipoRecurso;

@RestController
@RequestMapping("/sm")
public class PresencaWS {

	private static final Logger log = LoggerFactory.getLogger(PresencaWS.class);

	
	@Autowired
	private PresencaHelper presencaHelper;

	@Autowired
	private sm.core.helper.MicroCicloHelper microCicloHelper;

	@Autowired
	private LoginHelper loginHelper;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	@Autowired
	private PermissaoHelper permissaoHelper;

	@Autowired
	private DashboardHelper dashboardHelper;

	/** Q10/D-J: sem identidade, como hoje (nao limpa). */
	private boolean podeClassificar(Identidade parmIdentidade) {
		return parmIdentidade == null || permissaoHelper.tem(parmIdentidade, PermissaoHelper.VER_PERFORMANCE);
	}

	@PutMapping("/presenca/{parmTenantId}")
	public String createPresenca(@RequestBody PresencaData presencaData, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		autorizacaoHelper.verificaCorpo(request, TipoRecurso.EQUIPA, presencaData.getId_escalao());
		// Faz o login e obtem informação do utilizador

		boolean resultado = false;
		log.info("PresencaWS | createPresenca | Start");
		log.info("PresencaWS | createPresenca | Escalao:" + presencaData.getEscalao_descricao());
		log.info("PresencaWS | createPresenca | Dia:" + presencaData.getData());

	
		PresencaHelper.limpaClassificacoes(podeClassificar(Identidade.de(request)), presencaData); // Q10
		resultado = presencaHelper.createPresenca(presencaData, parmTenantId);

		ObjectMapper mapper = new ObjectMapper();

		try {

			log.info("PresencaWS | createPresenca | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("PresencaWS | createPresenca | Error End");
		}

		return "";

	}

	@PutMapping("/updatepresenca/{idUtilizador}")
	@ResponseBody
	public String updatePresenca(@PathVariable String idUtilizador, @RequestBody PresencaData presencaData,
			HttpServletRequest request) {
		autorizacaoHelper.verificaCorpo(request, TipoRecurso.PRESENCA, presencaData.getId());
		// Faz o login e obtem informação do utilizador

		boolean resultado = false;
		log.info("PresencaWS | updatePresenca | Start");
		log.info("PresencaWS | updatePresenca | IdUtilizador:" + idUtilizador);
		log.info("PresencaWS | updatePresenca | IdPresenca:" + presencaData.getId());

		
		Identidade identidade = Identidade.de(request);
		resultado = presencaHelper.updatePresenca(presencaData, Integer.parseInt(idUtilizador),
				!podeClassificar(identidade), microCicloHelper.fisicosDaPresenca(presencaData.getId()));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("PresencaWS | updatePresenca | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("PresencaWS | updatePresenca | Error End");
		}

		return "";

	}

	@PutMapping("/getPresenca")
	@ResponseBody
	public String getPresenca() {
		// Faz o login e obtem informação do utilizador

		log.info("PresencaWS | getPresenca default() -> 1 | Start");

		ObjectMapper mapper = new ObjectMapper();
		PresencaData presenca = new PresencaData(1, 1, "15:00", 1, "Sub-7", "20240815", 1, "Nuno");

		presenca.addJogador(1, "Antonio", "", "");

		try {
			log.info("PresencaWS | getPresenca | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(presenca);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return "";

	}

	@GetMapping("/dashboard/getTotalTrainings/{parmEquipaID}")
	@ResponseBody
	public String getTotalTrainings(@PathVariable String parmEquipaID) {
		// Faz o login e obtem informação do utilizador

		log.info("PresencaWS | dashboard/totalTrainings | Start");
		log.info("PresencaWS | dashboard/totalTrainings | parmEquipaID:" + parmEquipaID);

		ObjectMapper mapper = new ObjectMapper();
		int numTreinos = presencaHelper.totalTrainings(Integer.parseInt(parmEquipaID));

		try {
			log.info("PresencaWS | dashboard/totalTrainings | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(numTreinos);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return "";

	}

	@GetMapping("/dashboard/getAverageAthletes/{parmEquipaID}")
	@ResponseBody
	public String getAverageAthletes(@PathVariable String parmEquipaID) {
		// Faz o login e obtem informação do utilizador

		log.info("PresencaWS | dashboard/getAverageAthletes | Start");
		log.info("PresencaWS | dashboard/getAverageAthletes | parmEquipaID:" + parmEquipaID);

		ObjectMapper mapper = new ObjectMapper();
		int numTreinos = presencaHelper.totalTrainings(Integer.parseInt(parmEquipaID));
		int numTotalAthletesPresent = presencaHelper.totalAthletesByEstado(Integer.parseInt(parmEquipaID), "Presente");
		int numMedia = 0;
		if (numTotalAthletesPresent > 0) {
			numMedia = numTotalAthletesPresent / numTreinos;
		}

		try {
			log.info("PresencaWS | dashboard/getAverageAthletes | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(numMedia);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return "";

	}

	@GetMapping("/dashboard/getAbsencePercentage/{parmEquipaID}")
	@ResponseBody
	public String getAbsencePercentage(@PathVariable String parmEquipaID) {
		// Faz o login e obtem informação do utilizador

		log.info("PresencaWS | dashboard/getAbsencePercentage | Start");
		log.info("PresencaWS | dashboard/getAbsencePercentage | parmEquipaID:" + parmEquipaID);

		ObjectMapper mapper = new ObjectMapper();
		

		int numTotalAthletesPresent = presencaHelper.totalAthletesByEstado(Integer.parseInt(parmEquipaID), "Presente");
		int numTotalAthletes_FJ = presencaHelper.totalAthletesByEstado(Integer.parseInt(parmEquipaID),
				"Ausente (Avisou)");
		int numTotalAthletes_FI = presencaHelper.totalAthletesByEstado(Integer.parseInt(parmEquipaID),
				"Ausente (Não Avisou)");
		int numTotalAthletes_FL = presencaHelper.totalAthletesByEstado(Integer.parseInt(parmEquipaID),
				"Lesão");
		double numMedia = 0;
		log.info(
				"PresencaWS | dashboard/getAbsencePercentage | numTotalAthletesPresent :" + numTotalAthletesPresent);
		log.info("PresencaWS | dashboard/getAbsencePercentage | numTotalAthletes_FJ :" + numTotalAthletes_FJ);
		log.info("PresencaWS | dashboard/getAbsencePercentage | numTotalAthletes_FI :" + numTotalAthletes_FI);
		log.info("PresencaWS | dashboard/getAbsencePercentage | numTotalAthletes_FL :" + numTotalAthletes_FL);

		int total = numTotalAthletesPresent + numTotalAthletes_FJ + numTotalAthletes_FI + numTotalAthletes_FL;

		if (numTotalAthletesPresent > 0) {
			numMedia = ((double) (numTotalAthletes_FJ + numTotalAthletes_FI + numTotalAthletes_FL) / total) * 100.0;
			numMedia = Math.round(numMedia * 100.0) / 100.0;

			log.info("PresencaWS | dashboard/getAbsencePercentage | numMedia :" + numMedia);
		}

		try {
			log.info("PresencaWS | dashboard/getAbsencePercentage | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(numMedia);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return "";

	}

	/**
	 * dashboard-treinos (E1): sempre com identidade, tenant e equipa do tenant (Q15); a permissao
	 * GERIR_PRESENCAS vem do interceptor. STAFF e ATLETA: 403.
	 */
	@PutMapping("/dashboard/resumoTreinos/{tenantId}/{idEquipa}/{periodo}")
	@ResponseBody
	public String resumoTreinos(@PathVariable String tenantId, @PathVariable String idEquipa,
			@PathVariable String periodo, HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, MicroCicloWS.numero(tenantId, "Tenant"));
		if (identidade.isAtleta()) {
			throw new AcessoNegadoException();
		}
		int equipa = MicroCicloWS.numero(idEquipa, "Equipa");
		if (!autorizacaoHelper.temAcessoAoRecurso(identidade, TipoRecurso.EQUIPA, equipa)) {
			throw new AcessoNegadoException();
		}
		if (!DashboardHelper.PERIODOS.contains(periodo)) {
			throw new PedidoInvalidoException("Período inválido.");
		}
		log.info("PresencaWS | dashboard/resumoTreinos | idEquipa:{} periodo:{}", equipa, periodo);
		return MicroCicloWS.json(dashboardHelper.resumoTreinos(identidade, equipa, periodo), "dashboard/resumoTreinos");
	}

	/**
	 * presencas-outros-escaloes (B2): sempre com identidade, tenant e equipa acessivel (como resumoTreinos); a
	 * permissao GERIR_PRESENCAS vem do interceptor. ATLETA: 403. Datas YYYYMMDD ou 1/1 ("Todos").
	 */
	@PutMapping("/getPresencasOutrosEscaloes/{tenantId}/{idEquipa}/{dataInicio}/{dataFim}")
	@ResponseBody
	public String getPresencasOutrosEscaloes(@PathVariable String tenantId, @PathVariable String idEquipa,
			@PathVariable String dataInicio, @PathVariable String dataFim, HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, MicroCicloWS.numero(tenantId, "Tenant"));
		if (identidade.isAtleta()) {
			throw new AcessoNegadoException();
		}
		int equipa = MicroCicloWS.numero(idEquipa, "Equipa");
		if (!autorizacaoHelper.temAcessoAoRecurso(identidade, TipoRecurso.EQUIPA, equipa)) {
			throw new AcessoNegadoException();
		}
		int ini = MicroCicloWS.numero(dataInicio, "Período");
		int fim = MicroCicloWS.numero(dataFim, "Período");
		boolean todos = ini == 1 && fim == 1;
		boolean datas = ini >= 19000101 && fim <= 99991231 && ini <= fim;
		if (!todos && !datas) {
			throw new PedidoInvalidoException("Período inválido.");
		}
		log.info("PresencaWS | getPresencasOutrosEscaloes | idEquipa:{} inicio:{} fim:{}", equipa, ini, fim);
		return MicroCicloWS.json(presencaHelper.loadPresencasOutrosEscaloes(ini, fim, equipa, identidade.getTenantId(),
				identidade.isAdmin() ? null : identidade.getIdUtilizador()), "getPresencasOutrosEscaloes");
	}

	@PutMapping("/getPresencaByDatas/{datas}")
	@ResponseBody
	public String getPresencasbyDatasID(@PathVariable String datas) {

		// Carregar equipa

		log.info("getPresencaByDatas | Start");
		log.info("getPresencaByDatas | datas e id :" + datas);

		String[] tmpDatas = datas.split("_");

		ArrayList<PresencaData> presencas = presencaHelper.loadPresencasbyData(Integer.parseInt(tmpDatas[0]),
				Integer.parseInt(tmpDatas[1]), Integer.parseInt(tmpDatas[2]));

		ObjectMapper mapper = new ObjectMapper();

		try {

			log.info("getPresencaByDatas | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(presencas);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("getPresencaByDatas | Error End");
		}

		log.error("getPresencaByDatas | Error End");
		return "";
	}

	@PutMapping("/isPresencabyEquipaDataHora/{datas}")
	@ResponseBody
	public String isPresencabyEquipaDataHora(@PathVariable String datas) {

		// Carregar equipa

		log.info("isPresencabyEquipaDataHora | Start");
		log.info("isPresencabyEquipaDataHora | data e hora:" + datas);

		String[] tmpDatas = datas.split("_");

		boolean presencas = presencaHelper.isPresencasbyEquipaDataHora(Integer.parseInt(tmpDatas[0]),
				Integer.parseInt(tmpDatas[1]), tmpDatas[2]);

		ObjectMapper mapper = new ObjectMapper();

		try {

			log.info("isPresencabyEquipaDataHora | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(presencas);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("isPresencabyEquipaDataHora | Error End");
		}

		log.error("isPresencabyEquipaDataHora | Error End");
		return "";
	}

	@PutMapping("/getPresencaById/{id}")
	@ResponseBody
	public String getPresencasbyId(@PathVariable String id) {

		// Carregar equipa

		log.info("getPresencasbyId | Start");
		log.info("getPresencasbyId | id:" + id);

		PresencaData presenca = presencaHelper.loadPresencasbyID(Integer.parseInt(id));
		if (presenca != null) {
			presenca.setFisicos(microCicloHelper.fisicosDaPresenca(presenca.getId()));
		}

		ObjectMapper mapper = new ObjectMapper();

		try {

			log.info("getPresencasbyId | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(presenca);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("getPresencasbyId | Error End");
		}

		log.error("getPresencasbyId | Error End");
		return "";
	}

	@PutMapping("/getHistoricoById/{id}")
	@ResponseBody
	public String getHistoricobyId(@PathVariable String id) {

		// Carregar equipa

		log.info("getHistoricobyId | Start");
		log.info("getHistoricobyId | id:" + id);

		ArrayList<String> presenca = presencaHelper.loadHistoricoByID(Integer.parseInt(id));

		ObjectMapper mapper = new ObjectMapper();

		try {

			log.info("getHistoricobyId | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(presenca);

			// return mapper.writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("getHistoricobyId | Error End");
		}

		log.error("getHistoricobyId | Error End");
		return "";
	}

	@PutMapping("/eliminarPresenca/{parms}")
	@ResponseBody
	public String eliminarPresenca(@PathVariable String parms, HttpServletRequest request) {

		// parms = idPresenca_idUtilizador_tenantId

		// D-D: com identidade, so o ADMIN (403 em qualquer authorization-mode)
		Identidade identidadePedido = Identidade.de(request);
		if (identidadePedido != null && !identidadePedido.isAdmin()) {
			throw new AcessoNegadoException();
		}

		boolean resultado = false;

		log.info("PresencaWS | eliminarPresenca | Start");
		log.info("PresencaWS | eliminarPresenca | parms:" + parms);

		String[] tmpParms = parms.split("_");

		int idPresenca = Integer.parseInt(tmpParms[0]);
		int idUtilizador = Integer.parseInt(tmpParms[1]);
		int tenantId = Integer.parseInt(tmpParms[2]);

		// revisao I1: com token v2, o utilizador e o tenant sao os do token (autor do
		// historico do Micro Ciclo), nao os da rota
		Identidade identidade = Identidade.de(request);
		if (identidade != null) {
			idUtilizador = identidade.getIdUtilizador();
			tenantId = identidade.getTenantId();
		}

		// valida se o utilizador tem perfil de Administrador
		UtilizadorData utilizador = loginHelper.getUser(idUtilizador, tenantId);

		if (!autorizacaoHelper.pertenceAoTenant(TipoRecurso.PRESENCA, idPresenca, tenantId)) {

			log.warn("PresencaWS | eliminarPresenca | Presença:" + idPresenca + " não pertence ao tenant:" + tenantId);

		} else if (utilizador != null && "ADMIN".equalsIgnoreCase(utilizador.getPerfil())) {

			log.info("PresencaWS | eliminarPresenca | Utilizador com perfil ADMIN, a eliminar a ficha:" + idPresenca);

			resultado = presencaHelper.deletePresenca(idPresenca, idUtilizador);

		} else {

			log.warn("PresencaWS | eliminarPresenca | Utilizador:" + idUtilizador
					+ " sem perfil ADMIN. Eliminação não autorizada.");
		}

		ObjectMapper mapper = new ObjectMapper();

		try {

			log.info("PresencaWS | eliminarPresenca | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);

		} catch (JsonProcessingException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			log.error("PresencaWS | eliminarPresenca | Error End");
		}

		log.error("PresencaWS | eliminarPresenca | Error End");
		return "";
	}

}
