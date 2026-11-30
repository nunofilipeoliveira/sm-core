package sm.core.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import sm.core.data.JogadorData;
import sm.core.data.PerformanceConfigData;
import sm.core.data.PerformanceEquipaData;
import sm.core.data.PerformanceResumoJogadorData;
import sm.core.data.UtilizadorData;
import jakarta.servlet.http.HttpServletRequest;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.JogadorHelper;
import sm.core.helper.LoginHelper;
import sm.core.helper.PerformanceHelper;
import sm.core.helper.PermissaoHelper;
import sm.core.security.Identidade;
import sm.core.security.TipoRecurso;

/**
 * Endpoints de análise de Performance dos atletas nos treinos. Com identidade, acesso a
 * quem tem a permissão VER_PERFORMANCE (gestao-perfis; nos 3 endpoints com permissão na
 * regra, o interceptor já recusou com 403). Sem identidade (token ausente ou antigo, D-J),
 * acesso restrito a ADMIN ou TREINADOR, lido da BD.
 */
@RestController
@RequestMapping("/sm")
public class PerformanceWS {

	private static final Logger log = LoggerFactory.getLogger(PerformanceWS.class);

	@Autowired
	private PerformanceHelper performanceHelper;

	@Autowired
	private LoginHelper loginHelper;

	@Autowired
	private JogadorHelper jogadorHelper;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	@Autowired
	private PermissaoHelper permissaoHelper;

	private boolean podeVerPerformance(HttpServletRequest request, int idUtilizador, int tenantId) {
		Identidade identidade = Identidade.de(request);
		if (identidade != null) {
			return permissaoHelper.tem(identidade, PermissaoHelper.VER_PERFORMANCE);
		}
		UtilizadorData utilizador = loginHelper.getUser(idUtilizador, tenantId);
		if (utilizador == null || utilizador.getPerfil() == null) {
			return false;
		}
		String perfil = utilizador.getPerfil().toUpperCase();
		return "ADMIN".equals(perfil) || "TREINADOR".equals(perfil);
	}

	@GetMapping("/performance/equipa/{idEquipa}/{idUtilizador}/{tenantId}")
	@ResponseBody
	public String getPerformanceEquipa(@PathVariable String idEquipa, @PathVariable String idUtilizador,
			@PathVariable String tenantId, @RequestParam(required = false) Integer idJogador,
			@RequestParam(required = false) Integer dataInicio, @RequestParam(required = false) Integer dataFim,
			HttpServletRequest request) {

		log.info("PerformanceWS | getPerformanceEquipa | idEquipa:{} idUtilizador:{}", idEquipa, idUtilizador);

		ObjectMapper mapper = new ObjectMapper();

		if (!podeVerPerformance(request, Integer.parseInt(idUtilizador), Integer.parseInt(tenantId))) {
			log.warn("PerformanceWS | getPerformanceEquipa | Utilizador {} sem permissão (requer ADMIN/TREINADOR)",
					idUtilizador);
			try {
				return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(new PerformanceEquipaData());
			} catch (JsonProcessingException e) {
				e.printStackTrace();
				return "";
			}
		}

		// Configuração da equipa: se a visualização de performance estiver
		// desativada, devolve o resumo vazio.
		PerformanceConfigData configEquipa = performanceHelper.getPerformanceConfig(Integer.parseInt(idEquipa));
		if (!configEquipa.isPermitir_visualizacao()) {
			log.info("PerformanceWS | getPerformanceEquipa | Visualização de performance desativada para a equipa {}",
					idEquipa);
			try {
				return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(new PerformanceEquipaData());
			} catch (JsonProcessingException e) {
				e.printStackTrace();
				return "";
			}
		}

		PerformanceEquipaData resultado = performanceHelper.getResumoEquipa(Integer.parseInt(idEquipa), idJogador,
				dataInicio, dataFim);

		try {
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("PerformanceWS | getPerformanceEquipa | Error End");
		}

		return "";
	}

	@GetMapping("/performance/jogador/{idJogador}/{idUtilizador}/{tenantId}")
	@ResponseBody
	public String getPerformanceJogador(@PathVariable String idJogador, @PathVariable String idUtilizador,
			@PathVariable String tenantId, @RequestParam(required = false) Integer dataInicio,
			@RequestParam(required = false) Integer dataFim, HttpServletRequest request) {

		log.info("PerformanceWS | getPerformanceJogador | idJogador:{} idUtilizador:{}", idJogador, idUtilizador);

		ObjectMapper mapper = new ObjectMapper();

		if (!podeVerPerformance(request, Integer.parseInt(idUtilizador), Integer.parseInt(tenantId))) {
			log.warn("PerformanceWS | getPerformanceJogador | Utilizador {} sem permissão (requer ADMIN/TREINADOR)",
					idUtilizador);
			try {
				return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(new PerformanceResumoJogadorData());
			} catch (JsonProcessingException e) {
				e.printStackTrace();
				return "";
			}
		}

		JogadorData jogador = jogadorHelper.getJogadorbyID(Integer.parseInt(idJogador));
		String nomeJogador = jogador != null ? jogador.getNome() : "";

		PerformanceResumoJogadorData resumo = performanceHelper.getResumoJogador(Integer.parseInt(idJogador),
				nomeJogador, dataInicio, dataFim);

		try {
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resumo);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("PerformanceWS | getPerformanceJogador | Error End");
		}

		return "";
	}

	/**
	 * Configuração de performance da equipa (registo e visualização).
	 * Sem permissão devolve a configuração com as funcionalidades desativadas.
	 */
	@GetMapping("/performance/config/{idEquipa}/{idUtilizador}/{tenantId}")
	@ResponseBody
	public String getPerformanceConfig(@PathVariable String idEquipa, @PathVariable String idUtilizador,
			@PathVariable String tenantId, HttpServletRequest request) {

		log.info("PerformanceWS | getPerformanceConfig | idEquipa:{} idUtilizador:{}", idEquipa, idUtilizador);

		ObjectMapper mapper = new ObjectMapper();

		PerformanceConfigData config = new PerformanceConfigData();
		config.setId_equipa(Integer.parseInt(idEquipa));

		// D-C: sem VER_PERFORMANCE fica 200 com as flags a false (nao 403)
		if (!podeVerPerformance(request, Integer.parseInt(idUtilizador), Integer.parseInt(tenantId))) {
			log.warn("PerformanceWS | getPerformanceConfig | Utilizador {} sem permissão (requer ADMIN/TREINADOR)",
					idUtilizador);
			config.setPermitir_registo(false);
			config.setPermitir_visualizacao(false);
			try {
				return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(config);
			} catch (JsonProcessingException e) {
				e.printStackTrace();
				return "";
			}
		}

		try {
			return mapper.writerWithDefaultPrettyPrinter()
					.writeValueAsString(performanceHelper.getPerformanceConfig(Integer.parseInt(idEquipa)));
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("PerformanceWS | getPerformanceConfig | Error End");
		}

		return "";
	}

	/**
	 * Grava a configuração de performance da equipa (requer ADMIN/TREINADOR).
	 */
	@PutMapping("/performance/config/{idUtilizador}/{tenantId}")
	@ResponseBody
	public String gravarPerformanceConfig(@PathVariable String idUtilizador, @PathVariable String tenantId,
			@RequestBody PerformanceConfigData parmConfig, HttpServletRequest request) {

		autorizacaoHelper.verificaCorpo(request, TipoRecurso.EQUIPA, parmConfig.getId_equipa());

		log.info("PerformanceWS | gravarPerformanceConfig | idUtilizador:{} idEquipa:{}", idUtilizador,
				parmConfig.getId_equipa());

		ObjectMapper mapper = new ObjectMapper();

		if (!podeVerPerformance(request, Integer.parseInt(idUtilizador), Integer.parseInt(tenantId))) {
			log.warn("PerformanceWS | gravarPerformanceConfig | Utilizador {} sem permissão (requer ADMIN/TREINADOR)",
					idUtilizador);
			try {
				return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(false);
			} catch (JsonProcessingException e) {
				e.printStackTrace();
				return "";
			}
		}

		if (parmConfig.getId_equipa() <= 0) {
			log.warn("PerformanceWS | gravarPerformanceConfig | id_equipa inválido: {}", parmConfig.getId_equipa());
			try {
				return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(false);
			} catch (JsonProcessingException e) {
				e.printStackTrace();
				return "";
			}
		}

		boolean resultado = performanceHelper.gravarPerformanceConfig(parmConfig, Integer.parseInt(idUtilizador));

		try {
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("PerformanceWS | gravarPerformanceConfig | Error End");
		}

		return "";
	}

}
