package com.awannada.filmrecommender;

import java.util.List;

import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class MovieCatalogSeeder implements CommandLineRunner {

	private final MovieRepository movieRepository;

	public MovieCatalogSeeder(MovieRepository movieRepository) {
		this.movieRepository = movieRepository;
	}

	@Override
	public void run(String... args) {
		seedCatalog();
	}

	public void seedCatalog() {
		for (Movie movie : curatedMovies()) {
			if (!movieRepository.existsByTitleAndReleaseYear(movie.getTitle(), movie.getReleaseYear())) {
				movieRepository.save(movie);
			}
		}
	}

	private List<Movie> curatedMovies() {
		return List.of(
				new Movie("The Dark Knight", 2008, "Action",
						"A masked hero confronts a rising threat that puts a city and its sense of order at risk."),
				new Movie("Mad Max: Fury Road", 2015, "Action",
						"A relentless journey across a harsh landscape tests survival, trust, and freedom."),
				new Movie("Top Gun: Maverick", 2022, "Action",
						"A veteran test pilot trains a new generation of aviators for an almost impossible tactical mission."),
				new Movie("Inception", 2010, "Action",
						"A skilled extractor leads a team into layered dreams to plant an idea inside a target's subconscious."),
				new Movie("The Raid", 2011, "Action",
						"An elite tactical squad must fight floor by floor through a heavily guarded high-rise building."),
				new Movie("Spirited Away", 2001, "Animation",
						"A young traveler navigates a mysterious spirit world while searching for a way home."),
				new Movie("Coco", 2017, "Animation",
						"A curious child discovers how music, family, and memory connect across generations."),
				new Movie("Spider-Man: Into the Spider-Verse", 2018, "Animation",
						"A teenager discovers hero responsibility when counterparts from parallel dimensions cross paths."),
				new Movie("Inside Out", 2015, "Animation",
						"Personified emotions guide a young girl through a major life move and growing up."),
				new Movie("WALL-E", 2008, "Animation",
						"A lonely waste-collecting robot on an abandoned Earth embarks on a space journey that shapes humanity's fate."),
				new Movie("Groundhog Day", 1993, "Comedy",
						"A cynical broadcaster repeatedly relives one day and slowly changes how he treats others."),
				new Movie("The Grand Budapest Hotel", 2014, "Comedy",
						"A hotel concierge and his apprentice become entangled in an elegant caper."),
				new Movie("The Truman Show", 1998, "Comedy",
						"An ordinary man gradually realizes his entire hometown and life are part of a round-the-clock television broadcast."),
				new Movie("3 Idiots", 2009, "Comedy",
						"Two friends search for their long-lost college companion while recalling how he challenged rigid academic pressure."),
				new Movie("School of Rock", 2003, "Comedy",
						"An enthusiastic guitarist poses as a substitute teacher and turns a disciplined class into a rock band."),
				new Movie("Hidden Figures", 2016, "Drama",
						"Three mathematicians use their expertise to help a pioneering space program succeed."),
				new Movie("The Shawshank Redemption", 1994, "Drama",
						"A long friendship offers hope and resilience inside a prison system."),
				new Movie("Whiplash", 2014, "Drama",
						"An ambitious young jazz drummer pushes his limits under an uncompromising conservatory instructor."),
				new Movie("The Pursuit of Happyness", 2006, "Drama",
						"A determined father overcomes homelessness while competing for an unpaid brokerage internship."),
				new Movie("Parasite", 2019, "Drama",
						"A struggling family infiltrates the household of a wealthy family with unexpected consequences."),
				new Movie("Knives Out", 2019, "Mystery",
						"A sharp investigator untangles conflicting accounts after a wealthy family gathering."),
				new Movie("The Prestige", 2006, "Mystery",
						"Two rival performers pursue an obsession that blurs illusion and personal cost."),
				new Movie("Shutter Island", 2010, "Mystery",
						"Two marshals investigate a disappearance at a remote island facility shrouded in secrets and storms."),
				new Movie("Zodiac", 2007, "Mystery",
						"Journalists and detectives spend years deciphering cryptic letters in search of an elusive killer."),
				new Movie("Rear Window", 1954, "Mystery",
						"A recuperating photographer observes his neighbors from his apartment and suspects a crime across the courtyard."),
				new Movie("Before Sunrise", 1995, "Romance",
						"Two travelers spend one evening talking and exploring a city together."),
				new Movie("Pride & Prejudice", 2005, "Romance",
						"A spirited young woman and a reserved landowner reconsider first impressions."),
				new Movie("La La Land", 2016, "Romance",
						"A jazz pianist and an aspiring actress balance love and artistic ambition in Los Angeles."),
				new Movie("Eternal Sunshine of the Spotless Mind", 2004, "Romance",
						"After a painful breakup, a couple undergoes a procedure to erase memories of each other."),
				new Movie("About Time", 2013, "Romance",
						"A young man discovers he can revisit moments in his own past and learns to appreciate everyday life."),
				new Movie("Arrival", 2016, "Science Fiction",
						"A linguist works to communicate with visitors whose arrival challenges familiar ideas of time."),
				new Movie("Interstellar", 2014, "Science Fiction",
						"Explorers travel beyond Earth in search of a future for humanity."),
				new Movie("Blade Runner 2049", 2017, "Science Fiction",
						"A young blade runner uncovers a long-buried secret that leads him to track down a missing former officer."),
				new Movie("The Martian", 2015, "Science Fiction",
						"An astronaut stranded alone on Mars uses science and ingenuity to survive until rescue."),
				new Movie("Ex Machina", 2014, "Science Fiction",
						"A programmer is invited to a secluded estate to evaluate the consciousness of an advanced humanoid AI.")
		);
	}
}
