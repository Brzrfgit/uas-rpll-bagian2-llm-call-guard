package com.awannada.filmrecommender;

import jakarta.validation.Valid;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class HomeController {

	private final MovieRepository movieRepository;
	private final RecommendationRequestRepository requestRepository;
	private final DiscoveryRequestRepository discoveryRequestRepository;
	private final MovieRecommendationService recommendationService;
	private final MovieDiscoveryService discoveryService;

	public HomeController(
			MovieRepository movieRepository,
			RecommendationRequestRepository requestRepository,
			DiscoveryRequestRepository discoveryRequestRepository,
			MovieRecommendationService recommendationService,
			MovieDiscoveryService discoveryService) {
		this.movieRepository = movieRepository;
		this.requestRepository = requestRepository;
		this.discoveryRequestRepository = discoveryRequestRepository;
		this.recommendationService = recommendationService;
		this.discoveryService = discoveryService;
	}

	@GetMapping({ "/", "/index", "/index.html" })
	public String home(Model model) {
		model.addAttribute("genres", movieRepository.findDistinctGenres());
		model.addAttribute("catalogMovies", movieRepository.findAllByOrderByGenreAscTitleAsc());
		model.addAttribute("history", requestRepository.findAllByOrderByCreatedAtDesc());
		model.addAttribute("discoveryHistory", discoveryRequestRepository.findAllByOrderByCreatedAtDesc());
		if (!model.containsAttribute("recommendationForm") || model.getAttribute("recommendationForm") == null) {
			model.addAttribute("recommendationForm", new RecommendationForm("", "", SearchMode.CATALOG));
		}
		if (!model.containsAttribute("catalogMovieForm") || model.getAttribute("catalogMovieForm") == null) {
			model.addAttribute("catalogMovieForm", new CatalogMovieForm("", 2024, "", ""));
		}
		return "index";
	}

	@PostMapping("/recommendations")
	public String recommend(
			@Valid @ModelAttribute("recommendationForm") RecommendationForm form,
			BindingResult bindingResult,
			RedirectAttributes redirectAttributes) {
		if (bindingResult.hasErrors()) {
			redirectAttributes.addFlashAttribute("recommendationForm", form);
			redirectAttributes.addFlashAttribute(
					BindingResult.MODEL_KEY_PREFIX + "recommendationForm", bindingResult);
			return "redirect:/";
		}

		if (form.mode() == SearchMode.DISCOVERY) {
			redirectAttributes.addFlashAttribute("discoveryOutcome", discoveryService.discover(form));
			redirectAttributes.addFlashAttribute(
					"recommendationForm", new RecommendationForm(form.genre(), "", SearchMode.DISCOVERY));
		}
		else {
			redirectAttributes.addFlashAttribute("recommendationOutcome", recommendationService.recommend(form));
		}
		return "redirect:/";
	}

	@PostMapping("/catalog/from-discovery/{suggestionId}")
	public String saveDiscoveryToCatalog(
			@PathVariable Long suggestionId,
			RedirectAttributes redirectAttributes) {
		try {
			MovieDiscoveryService.CatalogSaveResult result = discoveryService.promoteSuggestionToCatalog(suggestionId);
			Movie movie = result.movie();
			String message = result.created()
					? "Added '" + movie.getTitle() + " (" + movie.getReleaseYear() + ")' to the curated catalog."
					: "'" + movie.getTitle() + " (" + movie.getReleaseYear() + ")' is already in the curated catalog.";
			redirectAttributes.addFlashAttribute("catalogNotice", message);
		}
		catch (IllegalArgumentException exception) {
			redirectAttributes.addFlashAttribute("catalogError", exception.getMessage());
		}
		return "redirect:/";
	}

	@PostMapping("/catalog/movies")
	public String addCatalogMovie(
			@Valid @ModelAttribute("catalogMovieForm") CatalogMovieForm form,
			BindingResult bindingResult,
			RedirectAttributes redirectAttributes) {
		if (bindingResult.hasErrors()) {
			redirectAttributes.addFlashAttribute("catalogMovieForm", form);
			redirectAttributes.addFlashAttribute(
					BindingResult.MODEL_KEY_PREFIX + "catalogMovieForm", bindingResult);
			redirectAttributes.addFlashAttribute("openCatalogPanel", true);
			return "redirect:/";
		}

		MovieDiscoveryService.CatalogSaveResult result = discoveryService.addCatalogMovie(form);
		Movie movie = result.movie();
		String message = result.created()
				? "Added '" + movie.getTitle() + " (" + movie.getReleaseYear() + ")' to the curated catalog."
				: "'" + movie.getTitle() + " (" + movie.getReleaseYear() + ")' is already in the curated catalog.";
		redirectAttributes.addFlashAttribute("catalogNotice", message);
		redirectAttributes.addFlashAttribute("openCatalogPanel", true);
		return "redirect:/";
	}
}
